GC V2Ray v1.10.2 bổ sung hai thay đổi cho kết nối proxy và mạng di động.

- Outbound proxy dùng cùng tùy chọn socket với `direct` (UseIP và Happy Eyeballs), bỏ bước chuyển dữ liệu qua `dialerProxy: "direct"`. Với chuỗi proxy, chỉ hop đầu kết nối thẳng ra mạng. Mỗi hop sau vẫn đi qua hop ngay trước nó.
- Khi tắt IPv6, ứng dụng miễn chặn UID 1001 (radio) như trên IPv4 để tránh gián đoạn đăng ký IMS của nhà mạng cho VoLTE và SMS.

**Các cải tiến từ v1.10.1 vẫn được giữ nguyên**

- Mặc định, Xray phân giải tên miền máy chủ outbound bằng DNS hiện tại của thiết bị khi kết nối, không ghim IP trong `dns.hosts`.
- TUN và bpf2socks chuyển hướng DNS TCP/UDP cổng 53 gửi tới địa chỉ IPv4 riêng trong dải LAN được bypass sang `1.1.1.1`. Ứng dụng và giao diện mạng được loại trừ vẫn giữ nguyên.
- Tắt DNS Configuration sẽ dùng giá trị mặc định và giữ các giá trị đã lưu để bật lại.
- bpf2socks sửa vòng lặp truy vấn DNS của Xray và rò rỉ DNS qua netd.
- Khi tắt IPv6 trong bpf2socks, kết nối IPv6 báo lỗi ngay để ứng dụng có thể chuyển sang IPv4.

**Cài đặt** — Có thể cài đè các bản chính thức v1.10.0 và v1.10.1. Với v1.9.1 hoặc cũ hơn, hãy xuất cấu hình ra ngoài ứng dụng trước khi gỡ bản cũ vì khóa ký đã thay đổi từ v1.10.0.
