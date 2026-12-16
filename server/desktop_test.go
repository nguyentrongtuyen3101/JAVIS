package main

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestDesktopRun(t *testing.T) {
	yt := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("search_query") == "trả cho em" {
			w.Write([]byte(`x"videoRenderer":{"videoId":"SGeUbfnnHM4","a":1},"videoRenderer":{"videoId":"t_LHiuPrCU4"`))
		}
	}))
	defer yt.Close()

	for _, tc := range []struct {
		name      string
		action    Action
		launchErr error
		want      string
		saysDone  bool
	}{
		{"bật nhạc", Action{"play_youtube", "trả cho em"}, nil, "xdg-open https://www.youtube.com/watch?v=SGeUbfnnHM4", true},
		{"không có video", Action{"play_youtube", "a&b"}, nil, "xdg-open https://www.youtube.com/results?search_query=a%26b", false},
		{"mở link", Action{"open_url", "https://example.com"}, nil, "xdg-open https://example.com", true},
		{"mở app web", Action{"open_app", "youtube"}, nil, "xdg-open https://www.youtube.com/", true},
		{"mở app", Action{"open_app", "vscode"}, nil, "gtk-launch code", true},
		{"app lạ", Action{"open_app", "rm"}, nil, "", false},
		{"mở hỏng", Action{"open_app", "chrome"}, errors.New("hỏng"), "gtk-launch google-chrome", false},
	} {
		t.Run(tc.name, func(t *testing.T) {
			got := ""
			d := Desktop{youtube: yt.URL, launch: func(name string, args ...string) error {
				got = name + " " + strings.Join(args, " ")
				return tc.launchErr
			}}
			r := d.Run(context.Background(), Reply{Say: "xong", Actions: []Action{tc.action}})
			if got != tc.want {
				t.Errorf("đã chạy %q, cần %q", got, tc.want)
			}
			if (r.Say == "xong") != tc.saysDone || r.Actions == nil || len(r.Actions) != 0 {
				t.Errorf("trả lời sai: %+v", r)
			}
		})
	}
}

func TestLaunchDetached(t *testing.T) {
	if err := launchDetached("true"); err != nil {
		t.Error(err)
	}
	if launchDetached("false") == nil || launchDetached("khong-co-lenh-nay") == nil {
		t.Error("cần báo lỗi")
	}
}
