GC V2Ray v1.10.1 cải thiện DNS và sửa lỗi kết nối trên Android.

- Xray dùng DNS hiện tại của thiết bị khi kết nối đến máy chủ outbound nếu bật tùy chọn phân giải bằng DNS hệ thống (mặc định). Địa chỉ IP không còn bị ghim trong `dns.hosts`.
- TUN và bpf2socks chuyển hướng truy vấn DNS TCP/UDP cổng 53 gửi tới địa chỉ IPv4 riêng trong dải LAN được bypass sang `1.1.1.1`. Các ứng dụng và giao diện mạng được loại trừ vẫn giữ nguyên.
- Khi tắt DNS Configuration, ứng dụng dùng giá trị mặc định và giữ cấu hình đã lưu để bật lại.
- Sửa vòng lặp truy vấn DNS của Xray gây timeout và rò rỉ DNS qua netd khi dùng bpf2socks.
- Khi tắt IPv6 trong bpf2socks, kết nối IPv6 báo lỗi ngay để ứng dụng có thể chuyển sang IPv4.

**Cài đặt** — Có thể cài đè bản chính thức v1.10.0. Nếu đang dùng v1.9.1 hoặc cũ hơn, hãy xuất cấu hình ra ngoài ứng dụng trước khi gỡ bản cũ vì khóa ký đã thay đổi từ v1.10.0.
