package main

import (
	"context"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"
	"time"
)

func TestGateway(t *testing.T) {
	canceled := make(chan struct{})
	pc := httptest.NewServer(newHandler(testToken, func(ctx context.Context, text, sid string) (Reply, error) {
		if text == "chờ" {
			<-ctx.Done()
			close(canceled)
			return Reply{}, ctx.Err()
		}
		return Reply{Say: text, Actions: []Action{}, SessionID: sid}, nil
	}))
	defer pc.Close()
	u, _ := url.Parse(pc.URL)
	gw := newGateway(testToken, u)
	ok := "Bearer " + testToken

	if code, _ := post(gw, "Bearer sai", `{"text":"a"}`); code != 401 {
		t.Errorf("sai token: %d", code)
	}
	if code, rep := post(gw, ok, `{"text":"chào","session_id":"`+testSession+`"}`); code != 200 || rep.Say != "chào" || rep.SessionID != testSession {
		t.Errorf("chuyển tiếp sai: %d %+v", code, rep)
	}
	if code, _ := post(gw, ok, `{`); code != 400 {
		t.Errorf("mã lỗi của PC phải giữ nguyên: %d", code)
	}

	// Điện thoại huỷ thì PC cũng phải dừng.
	front := httptest.NewServer(gw)
	defer front.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 200*time.Millisecond)
	defer cancel()
	askURL(ctx, front.URL, "chờ")
	select {
	case <-canceled:
	case <-time.After(3 * time.Second):
		t.Error("huỷ không tới được PC")
	}

	pc.Close()
	if code, rep := post(gw, ok, `{"text":"a"}`); code != 502 || rep.Say == "" {
		t.Errorf("PC tắt: %d %+v", code, rep)
	}
}

func askURL(ctx context.Context, base, text string) {
	req, _ := http.NewRequestWithContext(ctx, "POST", base+"/ask", strings.NewReader(`{"text":"`+text+`"}`))
	req.Header.Set("Authorization", "Bearer "+testToken)
	if res, err := http.DefaultClient.Do(req); err == nil {
		res.Body.Close()
	}
}
