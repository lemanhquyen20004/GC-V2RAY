**Quan trọng — thay đổi khóa ký từ v1.10.0.** Android không cho phép cài đè lên v1.9.1 hoặc bản cũ dùng khóa trước. Hãy xuất cấu hình và lưu bản sao bên ngoài ứng dụng trước khi gỡ bản cũ, sau đó cài bản mới và nhập lại cấu hình. Gỡ ứng dụng có thể xóa dữ liệu.

GC V2Ray v1.10.0 bổ sung hai tùy chọn cho chế độ root.

- **bpf2socks (thử nghiệm)** chuyển hướng TCP và UDP qua eBPF. TUN vẫn là mặc định. Nếu kernel không hỗ trợ hoặc cầu nối không khởi động được, engine dừng. Chọn lại TUN và khởi động lại.
- **Auto (Workaround)** ghim Xray vào giao diện mạng vật lý do Android cung cấp trên ROM bị lỗi định tuyến. Xray có thể dùng mạng hiện tại hoặc mạng gần nhất làm đường dự phòng.
- IPv6 ULA decoy hỗ trợ cả hai engine root. Kết nối IPv6 của Xray vẫn cần mạng có IPv6 gốc.
- WireGuard mặc định dùng ngăn xếp TCP/IP trong Xray với noKernelTun.

Khi dùng bpf2socks, hãy khởi động lại engine sau khi thay đổi Exclude Apps. ICMP không qua proxy. Phát Wi-Fi qua tc filter còn thử nghiệm.

Chọn ARM64 cho điện thoại ARM 64 bit hoặc Universal nếu chưa rõ kiến trúc máy.
