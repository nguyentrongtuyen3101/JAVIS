package main

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"
)

const (
	testToken   = "0123456789abcdef0123456789abcdef"
	testSession = "3b24cb66-47e9-46c3-ac1a-901888a4426b"
)

func post(h http.Handler, auth, body string) (int, Reply) {
	r := httptest.NewRequest("POST", "/ask", strings.NewReader(body))
	if auth != "" {
		r.Header.Set("Authorization", auth)
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	var rep Reply
	json.Unmarshal(w.Body.Bytes(), &rep)
	return w.Code, rep
}

func TestAsk(t *testing.T) {
	calls := 0
	h := newHandler(testToken, func(_ context.Context, text, sid string) (Reply, error) {
		calls++
		switch text {
		case "lỗi":
			return Reply{}, errors.New("chi tiết nội bộ")
		case "lâu":
			return Reply{}, context.DeadlineExceeded
		}
		return Reply{Say: text, Actions: []Action{}, SessionID: sid}, nil
	})
	ok := "Bearer " + testToken
	for _, tc := range []struct {
		name, auth, body string
		code, calls      int
	}{
		{"thiếu token", "", `{"text":"a"}`, 401, 0},
		{"sai token", "Bearer sai", `{"text":"a"}`, 401, 0},
		{"thiếu Bearer", testToken, `{"text":"a"}`, 401, 0},
		{"JSON hỏng", ok, `{`, 400, 0},
		{"câu trống", ok, `{"text":"  "}`, 400, 0},
		{"câu quá dài", ok, `{"text":"` + strings.Repeat("a", maxBody) + `"}`, 400, 0},
		{"mã phiên xấu", ok, `{"text":"a","session_id":"--help"}`, 400, 0},
		{"đúng", ok, `{"text":"a","session_id":"` + testSession + `"}`, 200, 1},
		{"claude lỗi", ok, `{"text":"lỗi"}`, 502, 1},
		{"quá giờ", ok, `{"text":"lâu"}`, 504, 1},
	} {
		t.Run(tc.name, func(t *testing.T) {
			calls = 0
			code, rep := post(h, tc.auth, tc.body)
			if code != tc.code || calls != tc.calls {
				t.Fatalf("code=%d calls=%d, cần %d và %d", code, calls, tc.code, tc.calls)
			}
			if rep.Say == "" || rep.Actions == nil || strings.Contains(rep.Say, "nội bộ") {
				t.Fatalf("câu trả lời không hợp lệ: %+v", rep)
			}
		})
	}
}

func TestAskBusy(t *testing.T) {
	started, release := make(chan struct{}), make(chan struct{})
	h := newHandler(testToken, func(context.Context, string, string) (Reply, error) {
		close(started)
		<-release
		return Reply{Say: "xong"}, nil
	})
	first := make(chan int)
	go func() { c, _ := post(h, "Bearer "+testToken, `{"text":"một"}`); first <- c }()
	<-started
	if c, _ := post(h, "Bearer "+testToken, `{"text":"hai"}`); c != 429 {
		t.Errorf("câu thứ hai: %d, cần 429", c)
	}
	close(release)
	if c := <-first; c != 200 {
		t.Errorf("câu đầu: %d, cần 200", c)
	}
}

// fakeClaude tạo một lệnh claude giả, ghi lại tham số và stdin.
func fakeClaude(t *testing.T, script string) Claude {
	t.Helper()
	dir := t.TempDir()
	bin := filepath.Join(dir, "claude")
	if err := os.WriteFile(bin, []byte("#!/bin/sh\n"+script), 0o755); err != nil {
		t.Fatal(err)
	}
	return Claude{Bin: bin, WorkDir: dir, Timeout: 5 * time.Second}
}

func TestClaudeAsk(t *testing.T) {
	c := fakeClaude(t, `cat > stdin; printf '%s\n' "$@" > args
echo '{"is_error":false,"session_id":"s1","structured_output":{"say":"Dạ","actions":[{"type":"open_app","target":" YouTube "},{"type":"open_url","target":"javascript:alert(1)"}]}}'`)
	rep, err := c.Ask(context.Background(), "--help", testSession, false)
	if err != nil {
		t.Fatal(err)
	}
	if rep.Say != "Dạ" || rep.SessionID != "s1" || !slices.Equal(rep.Actions, []Action{{"open_app", "youtube"}}) {
		t.Errorf("trả lời sai: %+v", rep)
	}
	stdin, _ := os.ReadFile(filepath.Join(c.WorkDir, "stdin"))
	args, _ := os.ReadFile(filepath.Join(c.WorkDir, "args"))
	if string(stdin) != "--help" || strings.Contains(string(args), "--help") {
		t.Errorf("câu nói phải đi qua stdin, stdin=%q", stdin)
	}
	if !strings.Contains(string(args), "--resume\n"+testSession) {
		t.Error("thiếu --resume")
	}
}

func TestClaudeErrors(t *testing.T) {
	for name, script := range map[string]string{
		"thoát lỗi":       `echo hong >&2; exit 1`,
		"không phải JSON": `echo xin chao`,
		"is_error":        `echo '{"is_error":true,"result":"hết hạn mức"}'`,
		"thiếu output":    `echo '{"is_error":false,"result":"a"}'`,
	} {
		t.Run(name, func(t *testing.T) {
			if _, err := fakeClaude(t, script).Ask(context.Background(), "a", "", false); err == nil {
				t.Fatal("cần báo lỗi")
			}
		})
	}
	c := fakeClaude(t, `exec sleep 10`)
	c.Timeout = 100 * time.Millisecond
	if _, err := c.Ask(context.Background(), "a", "", false); !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("cần lỗi quá giờ, có %v", err)
	}
}

func TestCheckListen(t *testing.T) {
	for addr, ok := range map[string]bool{
		"100.122.35.36:8787": true, "127.0.0.1:8787": true, "[::1]:8787": true,
		"0.0.0.0:8787": false, "[::]:8787": false, ":8787": false, "192.168.1.5:8787": false, "": false,
	} {
		if err := checkListen(addr); (err == nil) != ok {
			t.Errorf("%q: %v", addr, err)
		}
	}
}
