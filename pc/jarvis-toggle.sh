#!/bin/bash
# Nút bật/tắt Jarvis: bấm một lần là bật, bấm lần nữa là tắt.
here=$(dirname "$(readlink -f "$0")")
say() { notify-send -a Jarvis -i "$here/jarvis.png" "$1" "$2"; }

if systemctl --user is-active --quiet jarvis.service; then
  systemctl --user stop jarvis.service
  say "Jarvis đã tắt" "Bấm lại vào Jarvis để bật."
  exit
fi

systemctl --user reset-failed jarvis.service 2>/dev/null
systemctl --user start jarvis.service
sleep 1
if ! systemctl --user is-active --quiet jarvis.service; then
  say "Jarvis không bật được" "$(journalctl --user -u jarvis.service -n 1 -o cat)"
  exit 1
fi
# Container là cổng nhận lệnh từ điện thoại, chưa chạy thì bật luôn.
if timeout 60 docker compose -f "$here/../compose.yaml" up -d >/dev/null 2>&1; then
  say "Jarvis đã bật" "Nói trên điện thoại được rồi. Máy sẽ không tự khoá tới khi tắt Jarvis."
else
  say "Jarvis mới bật một nửa" "Docker chưa chạy. Mở Docker Desktop, chờ nó chạy rồi tắt và bật lại Jarvis."
fi
