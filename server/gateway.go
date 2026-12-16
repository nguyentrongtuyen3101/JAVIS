package main

import (
	"log"
	"net/http"
	"net/http/httputil"
	"net/url"
)

// newGateway kiểm token rồi chuyển câu nói tới server chạy trên PC.
// Dùng trong Docker: container không chạm được màn hình GNOME, nên phần điều khiển máy phải chạy ngoài container.
func newGateway(token string, upstream *url.URL) http.Handler {
	return requireToken(token, &httputil.ReverseProxy{
		Rewrite: func(r *httputil.ProxyRequest) { r.SetURL(upstream) },
		ErrorHandler: func(w http.ResponseWriter, r *http.Request, err error) {
			if r.Context().Err() != nil {
				return // điện thoại đã huỷ
			}
			log.Printf("không gọi được %s: %v", upstream, err)
			fail(w, http.StatusBadGateway, "Phần điều khiển trên máy tính chưa chạy, bạn bật nó lên nhé.")
		},
	})
}
