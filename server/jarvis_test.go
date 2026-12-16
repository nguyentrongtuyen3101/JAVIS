package main

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestIsApproval(t *testing.T) {
	for text, want := range map[string]bool{
		"đồng ý": true, "Đồng ý.": true, "ừ tôi đồng ý nhé": true,
		"không đồng ý": false, "tôi chưa đồng ý": false, "thôi đừng": false, "ok": false, "": false,
		"đồng ý xoá file này rồi mở thêm cho tôi bài nhạc": false,
	} {
		if isApproval(text) != want {
			t.Errorf("%q: cần %v", text, want)
		}
	}
}

// Lệnh bị chặn chỉ được bỏ chặn đúng một lượt, đúng phiên, ngay sau khi hỏi.
func TestApprovalFlow(t *testing.T) {
	const other = "91944f07-b348-42f8-8fbc-f22b9a0b3eb9"
	c := fakeClaude(t, `text=$(cat); printf '%s\n' "$@" > args
d='[]'; [ "$text" = "xoá" ] && d='[{"tool_name":"Bash"}]'
echo '{"session_id":"`+testSession+`","permission_denials":'"$d"',"structured_output":{"say":"Dạ","actions":[]}}'`)
	j := &Jarvis{claude: c, desktop: Desktop{}}
	for i, step := range []struct {
		text, session string
		approved      bool
	}{
		{"đồng ý", testSession, false}, // chưa có gì để đồng ý
		{"xoá", testSession, false},
		{"đồng ý", testSession, true},
		{"đồng ý", testSession, false}, // đã dùng hết
		{"xoá", testSession, false},
		{"đồng ý", other, false}, // phiên khác
		{"xoá", testSession, false},
		{"mấy giờ rồi", testSession, false},
		{"đồng ý", testSession, false}, // đã chuyển sang chuyện khác
	} {
		if _, err := j.Ask(context.Background(), step.text, step.session); err != nil {
			t.Fatal(err)
		}
		args, _ := os.ReadFile(filepath.Join(c.WorkDir, "args"))
		if approved := !strings.Contains(string(args), `"ask"`); approved != step.approved {
			t.Errorf("bước %d %q: approved=%v", i, step.text, approved)
		}
		if !strings.Contains(string(args), "Bash(sudo *)") {
			t.Errorf("bước %d: mất quy tắc cấm sudo", i)
		}
	}
}
