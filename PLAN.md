# Jarvis – trợ lý giọng nói trên điện thoại điều khiển Claude Code trên PC

## Mục tiêu
Bấm nút trên app Android rồi nói tiếng Việt để giao việc. Claude Code chạy trên PC xử lý
và **làm thật trên PC** (mở app, bật nhạc, sửa file, chạy lệnh...), sau đó app **đọc to câu trả lời**.
User coi như **không chạm được vào máy**: mọi thứ phải làm được chỉ bằng giọng nói, YouTube chỉ là một ví dụ.
Việc khó hoàn tác thì phải được user nói "đồng ý" trước. Mở app trên điện thoại là phần làm sau.

## Kiến trúc
```
APK Android (Kotlin)                            PC (Linux)
 Bấm nút → SpeechRecognizer (vi-VN) ──HTTP──►  Server Go  (/ask)
                                                  │  chạy: claude -p ... (headless, nhớ phiên bằng --resume)
                                                  ▼
 TextToSpeech (vi-VN) đọc "say"   ◄──JSON──  {"say": "...", "actions": [], "session_id": "..."}
                                                Server tự làm các hành động trên PC
```
- Điện thoại nối về PC qua **Tailscale** (cả hai máy cùng tài khoản), không mở cổng ra internet.
- App ↔ server xác thực bằng **token bí mật** (header `Authorization: Bearer ...`).

## Thành phần

### 1. Server Go (`server/`)
- `POST /ask` nhận `{ "text": "...", "session_id": "..." }` và trả về `{ "say": "...", "actions": [...], "session_id": "..." }`.
- Gọi `claude -p "<text>" --output-format json` (thêm `--resume <session_id>` để nhớ hội thoại),
  kèm system prompt bắt Claude **trả lời ngắn gọn để đọc thành tiếng** và trả JSON đúng dạng ở trên.
- Thư mục làm việc mặc định của Claude: cấu hình bằng biến môi trường.
- Claude có `Bash, Read, Glob, Grep, Edit, Write, WebSearch`, chạy ở `--permission-mode auto`. Quyền đặt ở `server/policy.go`:
  nhóm cấm hẳn (sudo, file bí mật, sửa DATN) và nhóm phải hỏi (xoá, tắt máy, git push, cài gói...).
- Nhìn và điều khiển màn hình: `server/screen.py` (MCP, chạy kèm mỗi câu) chụp ảnh, bấm, kéo, cuộn, gõ, nhấn phím qua API RemoteDesktop của GNOME.
- Lệnh bị chặn thì Claude hỏi lại bằng giọng nói. User nói "đồng ý" ngay câu sau, cùng phiên, thì server bỏ nhóm phải hỏi cho đúng một lượt.
- Chỉ lắng nghe trên IP Tailscale, đọc token từ `.env` (không commit).

### 2. App Android (`android/`) – Kotlin + Jetpack Compose
- Màn hình chính: nút micro lớn, hiển thị câu mình nói và câu trả lời.
- Nhận giọng nói bằng `SpeechRecognizer` (vi-VN), đọc bằng `TextToSpeech` (vi-VN).
- Thực hiện `actions`: `open_app` (YouTube `com.google.android.youtube`, Zalo...), `open_url`, `confirm`.
- Màn hình cài đặt: địa chỉ server (IP Tailscale) và token.
- HTTP bằng OkHttp. Build APK debug bằng Gradle.

## Các bước
| Bước | Việc | Xong khi |
|---|---|---|
| 0 ✅ | User cài JDK 17 + Tailscale (PC và điện thoại) | `java -version` chạy được, 2 máy thấy nhau trong Tailscale |
| 1 ✅ | Kiểm tra `claude -p` chạy được với tài khoản hiện tại | Gọi thử trả về JSON |
| 2 ✅ | Server Go `/ask` | `curl` từ điện thoại hoặc PC nhận được `say` + `actions` |
| 3 ✅ | App Android bản đầu: nói → gửi → đọc trả lời | Cài APK, hỏi và nghe được câu trả lời |
| 4a ✅ | Điều khiển PC: bật nhạc, mở app/link, sửa file, chạy lệnh | "Bật bài ..." thì PC phát nhạc |
| 4b | Mở YouTube, link, app khác trên điện thoại | "Mở YouTube trên điện thoại" thì app bật lên |
| 4c ✅ | Nhìn màn hình, dùng chuột và bàn phím trong mọi ứng dụng | "Chọn bài đầu tiên, bỏ quảng cáo" thì tự làm |
| 4d ✅ | App rảnh tay: gọi "Jarvis ơi...", không cần chạm điện thoại | Gọi tên và giao việc được khi không chạm máy |
| 5 ✅ | Xác nhận lệnh nguy hiểm bằng câu "đồng ý" | Lệnh xoá phải được user đồng ý (sửa file không hỏi, user muốn trao quyền rộng) |
| 7 ✅ | Đáp lại một câu ngay khi nghe xong, giao diện đen + `#008080`, logo mới (app 0.3) | Giao việc xong nghe được câu đáp rồi mới làm |
| 8 ✅ | Đóng gói Docker | `docker compose up -d` rồi điện thoại gọi được qua container |
| 9 ✅ | Nút bật/tắt Jarvis trên PC, không cần terminal (`pc/`) | Bấm nút là điện thoại gọi được |
| 6 (sau) | Nghe khi app chạy nền hoặc tắt màn hình, widget, trả lời dạng stream | Tuỳ chọn |

## Môi trường (cập nhật 17/12/2026 – bước 0 ĐÃ XONG)
- Có: Go, Node, OpenJDK 17.0.21, Android SDK ở `~/Android/Sdk` (build-tools 35.0.0 / 36.0.0, platform android-36).
- Cần `export ANDROID_HOME=$HOME/Android/Sdk` khi build.
- Tailscale đã chạy trên cả 2 máy:
  | Máy | Tailscale IP | Ghi chú |
  |---|---|---|
  | PC `nvit` | 100.122.35.36 | Linux, chạy server Go + Claude Code |
  | Điện thoại `shark-prs-h0` | 100.105.2.34 | **Android 11 (API 30)**, nên `minSdk` phải ≤ 30 |
- Điện thoại gọi server qua `http://100.122.35.36:<cổng>` (kênh Tailscale đã mã hoá).

### Kết quả bước 1 (17/12/2026)
- `claude -p ... --output-format json --tools ""` chạy được với login hiện tại, khoảng 2,7 giây/câu ngắn (không dùng công cụ).
- Server cần đọc các trường: `result` (câu trả lời), `session_id`, `is_error`. `--resume <session_id>` nhớ được hội thoại.
- Đã cài CLI riêng ở `~/.local/bin/claude` (2.1.348), server trỏ tới file này qua `CLAUDE_BIN`.

### Kết quả bước 2 (17/12/2026)
- Chạy: `cd server && go build -o jarvis-server . && ./jarvis-server`. Cấu hình ở `server/.env` (mẫu: `.env.example`), test bằng `go test ./...`.
- Địa chỉ: `http://100.122.35.36:8787`. Có `POST /ask` và `GET /health`, cả hai đều cần token.
- Đã thử `curl` từ PC với Claude thật: 4–17 giây/câu. Điện thoại đã nối được tới server (`/health` báo sai token khi mở bằng trình duyệt).
- Khi lỗi (400, 401, 429, 502, 504) server vẫn trả JSON có `say` để app đọc lên. Mỗi lúc chỉ xử lý một câu, câu chen vào nhận 429.
- Dạng trả lời do `--json-schema` ép.
- App phải cho phép HTTP không mã hoá tới IP của PC (`network_security_config`), vì Android 9+ mặc định chặn.
- Thời gian chờ của OkHttp phải dài hơn `CLAUDE_TIMEOUT` (5 phút).

### Kết quả bước 3 (17/12/2026)
- User đã cài APK và nói chuyện được với Jarvis trên điện thoại. File: `android/app/build/outputs/apk/debug/app-debug.apk`.
- Build: `cd android && ANDROID_HOME=$HOME/Android/Sdk ./gradlew testDebugUnitTest assembleDebug`.
- Phần mạng của app đã gọi được server và Claude thật từ PC (test `talksToRealServer`, cần `JARVIS_TEST_URL` và `JARVIS_TEST_TOKEN`).
- IP của PC được ghi trong `network_security_config.xml`. Đổi IP thì phải sửa ở đó rồi build lại.
- App chưa làm gì với `actions`, việc này thuộc bước 4b.

### Kết quả bước 4a và 5 (17/12/2026)
- Đã thử thật trên PC: bật và dừng nhạc YouTube, xem ổ cứng/RAM, xoá thư mục giả (bị chặn, nói "đồng ý" mới xoá), đòi đọc `.env` (bị chặn).
- Server phải chạy từ terminal trong phiên GNOME thì mới mở được cửa sổ.
- Bật nhạc: server lấy video đầu tiên trong trang tìm kiếm YouTube. YouTube đổi trang thì có thể hỏng, khi đó server mở trang tìm kiếm.
- Mỗi câu tối đa 5 phút, việc dài hơn sẽ bị dừng giữa chừng.

### Kết quả bước 4c (17/12/2026)
- Đã thử thật: chọn video đầu tiên và bỏ quảng cáo (93 giây, gồm chờ quảng cáo không bỏ qua được), viết ghi chú trong trình soạn thảo,
  gõ và gửi tin trên trang giả (hỏi trước khi gửi). Huỷ giữa chừng thì chuột phím dừng trong vài giây.
- Mỗi bước nhìn và bấm mất khoảng 3 giây. Không cần `sudo`. Chỉ điều khiển màn hình chính.
- GNOME chỉ gửi hình khi màn hình thay đổi, nên `screen.py` nhích chuột 1 pixel để lấy khung đầu tiên.
- Gõ chữ bằng cách dán qua clipboard, nên nội dung clipboard cũ của user bị thay.
- **Màn hình khoá thì không điều khiển được**, và máy đang tự khoá sau 5 phút. Chạy server bằng `gnome-session-inhibit --inhibit idle ./jarvis-server` để không tự khoá.

### Kết quả bước 4d (17/12/2026)
- User đã thử bản 0.2 trên điện thoại và báo ổn. App phải đang mở và sáng màn hình thì mới nghe được.
- Máy có thể ghi "Jarvis" thành chữ khác. Xem dòng "Nghe thấy" trên app rồi thêm vào ô "Từ gọi" trong Cài đặt.

### Kết quả bước 7 (17/12/2026)
- App đọc một câu như "Dạ, để tôi làm ngay." ngay khi gửi yêu cầu, đọc xong mới nghe "Jarvis dừng lại". Câu đáp nằm ở `ACKS` trong `JarvisViewModel.kt`.
- Giao diện đã xem qua ảnh render trên PC. **Bản 0.3 chưa thử trên điện thoại.**
- Logo lấy từ ảnh `.jpg` ở thư mục gốc, đã cắt thành `ic_launcher_foreground.webp` (icon) và `logo.webp` (trong app).

### Kết quả bước 8 (17/12/2026)
- Container không chạm được màn hình, chuột, phím của PC (Docker Desktop chạy trong máy ảo). Nên container chỉ là **cổng vào**:
  kiểm token rồi chuyển tới server trên PC. Phần chạy Claude và điều khiển máy vẫn chạy ngoài container, chỉ nghe ở localhost.
  `Điện thoại → container 100.122.35.36:8787 → PC 127.0.0.1:8788 → Claude`
- Chạy (tắt server cũ trước, vì trùng cổng 8787):
  ```bash
  docker compose up -d --build
  cd server && go build -o jarvis-server . && gnome-session-inhibit --inhibit idle ./jarvis-server -listen 127.0.0.1:8788
  ```
- Không muốn dùng Docker thì `docker compose down` rồi chạy `./jarvis-server` như cũ.
- Đã thử với Claude thật ở cổng phụ: hỏi đáp, sai token, PC chưa chạy, huỷ giữa chừng. Cần Docker Desktop, vì `host.docker.internal` phải tới được localhost của PC.

### Kết quả bước 9 (17/12/2026)
- Cài nút: `./pc/install.sh` (gỡ: `./pc/install.sh --remove`). Bấm Super, gõ "Jarvis": bấm một lần là bật, bấm lần nữa là tắt.
- Nút bật phần điều khiển PC (dịch vụ systemd của user, `jarvis.service`), giữ máy không tự khoá, và bật container nếu nó chưa chạy. Không tự chạy khi đăng nhập.
- Tắt giữa chừng thì việc đang làm dừng hẳn, ứng dụng Jarvis đã mở vẫn còn. Xem log: `journalctl --user -u jarvis.service`.
- Sửa code server thì chạy lại `./pc/install.sh` rồi tắt và bật nút.

## Rủi ro / cần kiểm tra
- `claude -p` mất vài giây đến vài chục giây mỗi câu, nên app cần báo "đang xử lý" và câu trả lời phải ngắn.
- **Ai có token và vào được Tailscale thì điều khiển được PC.** Lộ token hoặc mất điện thoại thì đổi `JARVIS_TOKEN` ngay và gỡ máy đó khỏi Tailscale.
- Danh sách chặn so theo tên lệnh nên không kín tuyệt đối (ví dụ xoá file bằng script Python). Lớp thứ hai là chế độ `auto` của Claude Code.
- Thao tác bằng chuột (gửi tin, mua hàng...) chỉ được chặn bằng lời dặn trong system prompt, không chặn cứng như lệnh.
- Ảnh chụp màn hình được gửi cho Claude để xử lý, gồm mọi thứ đang hiện trên đó.
- Rảnh tay: sau mỗi câu trả lời app nghe một câu không cần gọi tên, nên lời người khác nói lúc đó có thể bị hiểu thành lệnh.
- Khi user nói "đồng ý", cả nhóm phải hỏi được bỏ chặn trong lượt đó, không chỉ riêng lệnh đã hỏi.

## Ghi chú
- Phương án thay thế không cần code: Remote Control (`/remote-control`) cộng micro của bàn phím điện thoại,
  nhưng không có trả lời bằng giọng nói.
