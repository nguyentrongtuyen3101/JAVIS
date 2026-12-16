# Cổng vào của Jarvis: kiểm token rồi chuyển tới server chạy trên PC.
FROM golang:1.27.4-bookworm AS build
WORKDIR /src
COPY go.mod *.go ./
RUN CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /jarvis-server .

FROM scratch
COPY --from=build /jarvis-server /jarvis-server
USER 65532:65532
EXPOSE 8787
ENTRYPOINT ["/jarvis-server"]
