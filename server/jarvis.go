package main

import (
	"context"
	"log"
)

// Jarvis nối Claude với màn hình PC và giữ việc đang chờ đồng ý.
// newHandler chỉ cho chạy một câu mỗi lúc nên không cần khoá.
type Jarvis struct {
	claude  Claude
	desktop Desktop
	waiting string // phiên có lệnh vừa bị chặn, đang chờ người dùng đồng ý
}

func (j *Jarvis) Ask(ctx context.Context, text, sessionID string) (Reply, error) {
	approved := sessionID != "" && sessionID == j.waiting && isApproval(text)
	j.waiting = "" // sự đồng ý chỉ dùng được cho câu ngay sau đó
	if approved {
		log.Print("người dùng đã đồng ý, bỏ chặn cho lượt này")
	}
	reply, err := j.claude.Ask(ctx, text, sessionID, approved)
	if err != nil {
		return Reply{}, err
	}
	if reply.Blocked {
		j.waiting = reply.SessionID
	}
	return j.desktop.Run(ctx, reply), nil
}
