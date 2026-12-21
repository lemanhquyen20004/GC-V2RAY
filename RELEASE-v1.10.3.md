GC V2Ray v1.10.3 cải thiện kết nối khi đổi mạng, tắt màn hình và dùng dữ liệu di động.

- Xray tra cứu `localdns` và `gateway.local` theo mạng hiện tại. Đổi mạng không còn kích hoạt khởi động lại mềm Xray để cập nhật DNS.
- Ứng dụng ưu tiên proxy đang chạy khi kiểm tra cập nhật và tải APK. Nếu proxy không khả dụng hoặc yêu cầu thất bại, ứng dụng có thể kết nối trực tiếp.
- Chế độ upstream **Auto** lấy giao diện mạng vật lý từ Android và ghim Xray vào đó. Giá trị **Auto (Workaround)** đã lưu được coi là **Auto**.
- Chế độ root dùng UID 9999 cho Xray để giảm ảnh hưởng của Doze và tiết kiệm pin. Khi nâng cấp, dịch vụ dọn các quy tắc định tuyến của UID cũ.
- Sửa lỗi dữ liệu di động thường báo “No Service” khi tắt IPv6 bằng cách cho phép lưu lượng IPv6 đến từ giao diện di động và loopback trước quy tắc chặn của hotspot. [Lỗi #37](https://github.com/vincentng295/Magic_V2Ray/issues/37)

**Các thay đổi từ v1.10.2 vẫn được giữ nguyên**

- Mặc định, Xray dùng DNS hiện tại của thiết bị khi kết nối tới máy chủ outbound. Tắt DNS Configuration sẽ dùng các giá trị mặc định và giữ cấu hình đã lưu.
- Cả TUN và bpf2socks chuyển hướng DNS TCP/UDP cổng 53 gửi tới địa chỉ IPv4 riêng trong dải LAN được bypass sang `1.1.1.1`, trừ ứng dụng và giao diện được loại trừ.
- Outbound proxy dùng tùy chọn socket của `direct`. Trong chuỗi proxy, chỉ hop đầu kết nối thẳng ra mạng.
- UID radio 1001 được miễn chặn IPv6. bpf2socks tránh vòng lặp DNS của Xray và rò rỉ DNS qua netd. Khi tắt IPv6, kết nối IPv6 báo lỗi ngay để ứng dụng chuyển sang IPv4.

**Cài đặt** — Có thể cài đè các bản chính thức từ v1.10.0 đến v1.10.2. Với v1.9.1 hoặc cũ hơn, hãy xuất cấu hình ra ngoài ứng dụng trước khi gỡ bản cũ do đã đổi khóa ký.
