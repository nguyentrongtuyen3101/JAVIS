package main

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"net/url"
	"os/exec"
	"regexp"
	"strings"
	"syscall"
	"time"
)

// Ứng dụng được phép mở trên PC: tên Claude dùng -> link hoặc tên file .desktop.
var pcApps = map[string]string{
	"youtube":     "https://www.youtube.com/",
	"zalo":        "https://chat.zalo.me/",
	"chrome":      "google-chrome",
	"firefox":     "firefox_firefox",
	"vscode":      "code",
	"terminal":    "org.gnome.Ptyxis",
	"files":       "org.gnome.Nautilus",
	"calculator":  "org.gnome.Calculator",
	"text_editor": "org.gnome.TextEditor",
}

const youtubeURL = "https://www.youtube.com"

var videoRe = regexp.MustCompile(`"videoRenderer":\{"videoId":"([A-Za-z0-9_-]{11})"`)

// Desktop thực hiện hành động trên màn hình PC.
type Desktop struct {
	youtube string // địa chỉ YouTube, đổi được khi test
	launch  func(name string, args ...string) error
}

func newDesktop() Desktop { return Desktop{youtube: youtubeURL, launch: launchDetached} }

// Run làm lần lượt các hành động. Nếu có việc hỏng thì sửa "say" để không báo nhầm là đã xong.
// Hành động đã làm trên PC không được trả về, để điện thoại không làm lại lần nữa.
func (d Desktop) Run(ctx context.Context, r Reply) Reply {
	for _, a := range r.Actions {
		if err := d.do(ctx, a); err != nil {
			log.Printf("hành động %s lỗi: %v", a.Type, err)
			r.Say = "Tôi không mở được trên máy tính, bạn kiểm tra lại giúp nhé."
			if errors.Is(err, errNoVideo) {
				r.Say = "Tôi không tìm được đúng video nên đã mở trang tìm kiếm YouTube."
			}
		}
	}
	r.Actions = []Action{}
	return r
}

var errNoVideo = errors.New("không tìm được video")

func (d Desktop) do(ctx context.Context, a Action) error {
	switch a.Type {
	case "open_url":
		return d.launch("xdg-open", a.Target)
	case "open_app":
		target, ok := pcApps[a.Target]
		if !ok {
			return fmt.Errorf("ứng dụng không có trong danh sách: %q", a.Target)
		}
		if strings.HasPrefix(target, "https://") {
			return d.launch("xdg-open", target)
		}
		return d.launch("gtk-launch", target)
	case "play_youtube":
		id, err := d.findVideo(ctx, a.Target)
		if err != nil {
			if lerr := d.launch("xdg-open", youtubeURL+"/results?search_query="+url.QueryEscape(a.Target)); lerr != nil {
				return lerr
			}
			return fmt.Errorf("%w: %v", errNoVideo, err)
		}
		return d.launch("xdg-open", youtubeURL+"/watch?v="+id)
	}
	return fmt.Errorf("hành động lạ: %q", a.Type)
}

// findVideo lấy video đầu tiên trong trang tìm kiếm YouTube.
func (d Desktop) findVideo(ctx context.Context, query string) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, 10*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, d.youtube+"/results?search_query="+url.QueryEscape(query), nil)
	if err != nil {
		return "", err
	}
	req.Header.Set("User-Agent", "Mozilla/5.0")
	req.Header.Set("Accept-Language", "vi")
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		return "", err
	}
	defer res.Body.Close()
	if res.StatusCode != http.StatusOK {
		return "", fmt.Errorf("YouTube trả về %s", res.Status)
	}
	page, err := io.ReadAll(io.LimitReader(res.Body, 8<<20))
	if err != nil {
		return "", err
	}
	m := videoRe.FindSubmatch(page)
	if m == nil {
		return "", errors.New("trang tìm kiếm không có video")
	}
	return string(m[1]), nil
}

// launchDetached mở chương trình ở phiên riêng, để tắt server không làm tắt theo.
// Trình duyệt có thể chạy mãi, nên chỉ chờ một chút để bắt lỗi sớm.
func launchDetached(name string, args ...string) error {
	cmd := exec.Command(name, args...)
	cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
	if err := cmd.Start(); err != nil {
		return err
	}
	done := make(chan error, 1)
	go func() { done <- cmd.Wait() }()
	select {
	case err := <-done:
		return err
	case <-time.After(2 * time.Second):
		return nil
	}
}
