GC V2Ray v1.12.0 (241) tích hợp các thay đổi từ [Magic V2Ray v8.1.1](https://github.com/vincentng295/Magic_V2Ray/commit/11b1577) và [Xray-core 26.12.22](https://github.com/vincentng295/Xray-core/commit/83710ea6b40eb8c894519e43032e5df9111c67dc).

## Linux và Windows

- Máy chủ Linux amd64 và arm64 chạy dưới dạng dịch vụ systemd. Panel quản lý có mật khẩu. Kết nối đến máy chủ, bao gồm SSH và panel, dùng đường mạng vật lý.
- Tải [install.sh](https://github.com/lemanhquyen20004/GC-V2RAY/releases/download/gc-v2ray-v1.12.0/install.sh) và xem [hướng dẫn cài đặt](https://github.com/lemanhquyen20004/GC-V2RAY/blob/gc-v2ray-v1.12.0/docs/vi/README.md#linux). Dùng `sudo sh install.sh install --local` để giới hạn ở máy chủ hoặc `--tls` để dùng HTTPS với chứng chỉ tự ký. **Mặc định là HTTP trên mọi interface, mật khẩu được gửi không mã hóa. Trên mạng không tin cậy, hãy dùng --local, --tls hoặc VPN.**
- Lệnh `mv2 help` liệt kê cách xem trạng thái và địa chỉ panel, đổi tài khoản, cập nhật và gỡ dịch vụ. Dữ liệu nằm trong `/etc/gcv2ray`. Trình cài không tự mở tường lửa.
- Windows x64 có bộ cài WebView2. Cả hai nền tảng tự tìm DNS hệ thống, cho chọn interface upstream, chặn IPv6 tại TUN khi tắt, ẩn tùy chọn dành riêng cho Android và hiển thị phiên bản ứng dụng. Trên Linux, vào Cài đặt mạng để bật hoặc tắt chia sẻ qua proxy.

## Android và WebUI

- Trên máy root, bật IPv6, Advertise IPv6 to apps và Allow tether from proxy để quảng bá IPv6 mồi cho máy khách hotspot khi mạng ngoài thiếu IPv6. Dịch vụ thu hồi quảng bá khi có IPv6 thật hoặc khi dừng định tuyến.
- WebUI từ xa có tùy chọn nhớ tên đăng nhập và mật khẩu trong bộ nhớ trình duyệt. Chỉ bật trên thiết bị cá nhân. Bỏ chọn để xóa thông tin đã lưu.
- Menu node và danh mục nằm giữa màn hình và cuộn được. Tiêu đề giữ nút Lưu, Áp dụng và điều khiển Exclude Apps khi cuộn.
- Sau TCPing, Check HTTP hoặc Check IP cho cả danh mục, kết quả hiện cạnh từng node. Vào Cài đặt ứng dụng để bật popup nhật ký chi tiết, mặc định tắt.

## Định tuyến và DNS

- Direct dùng IP đích ban đầu nếu tên miền chỉ có được qua sniffing. DNS Direct và Proxy phục vụ ứng dụng và tra cứu định tuyến. DNS outbound phân giải tên máy chủ kết nối.
- Sửa lỗi lưu lượng hotspot tới máy chủ khác trùng cổng WebUI bị đi thẳng. TPROXY không còn nhận nhầm phản hồi của Xray tới ứng dụng là phản hồi WebUI.
