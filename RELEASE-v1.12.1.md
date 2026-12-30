GC V2Ray v1.12.1 (242) tích hợp các bản vá sau v8.1.1 đến [Magic V2Ray v8.1.4](https://github.com/vincentng295/Magic_V2Ray/commit/4dbf9ba) và cập nhật [Xray-core 26.12.22](https://github.com/vincentng295/Xray-core/commit/272c8b2d6d9858a08708d23d35b62f13993818b6).

**Sau khi cập nhật, hãy chọn lại node đang dùng** để ứng dụng tạo lại cấu hình. Nếu tự viết JSON, hãy chuyển các trường máy chủ từ `settings.servers[0]` vào `settings` cho SOCKS, HTTP và Shadowsocks. Đổi `mux` cũ sang `settings.multiplex` cho VLESS và VMess, bỏ `mux` ở các giao thức khác.

## Kết nối

- Sửa lỗi khởi động node SOCKS, HTTP, Shadowsocks và cầu nối proxy hotspot với định dạng mới của Xray.
- MUX hoạt động với VLESS và VMess. XTLS Vision chỉ ghép kênh UDP.
- Hysteria2 giữ đủ `user:pass` khi nhập link, sửa và chia sẻ node. Với link dùng `insecure=1`, cần cung cấp `pinSHA256` của chứng chỉ máy chủ vì Xray đã bỏ tùy chọn bỏ qua xác minh TLS.
- Decoy cải thiện việc chia TLS ClientHello, hỗ trợ tùy chỉnh cách cắt bản ghi TLS, đo số hop và lưu TTL thích ứng. Cải thiện phát hiện kết nối lỗi im lặng, gửi lại và khôi phục WinDivert trên Windows.

## Android và WebUI

- Ở chế độ non-root, **Apply proxy on** giữ các inbound cục bộ hoạt động khi máy dùng mạng ngoài lựa chọn. Lưu lượng của máy đi thẳng trên mạng đó. Xray khởi động lại khi chuyển giữa mạng được chọn và mạng ngoài lựa chọn.
- Xray trên Android được build với API 26 để tránh lỗi `CANNOT LINK EXECUTABLE` trên Android 8 và 9. Khi bắt tay TLS hệ thống thất bại trên các phiên bản này, ứng dụng thử lại bằng curl đi kèm cho các yêu cầu như cập nhật subscription.
- Khi sửa node rồi bấm Quay lại, có thể chọn **Lưu**, **Không lưu** hoặc **Tiếp tục sửa**. Sửa lỗi thoát WebUI khi bấm Quay lại ngay sau khi chuyển từ menu sang cửa sổ chỉnh sửa.
