GC V2Ray v1.11.0 dùng [Xray-core v26.12.22](https://github.com/vincentng295/Xray-core/commit/4eda90ce68488fe9f17dbabbd9328a923d6c6c17). Bản này tích hợp các thay đổi từ [Magic V2Ray v8.0](https://github.com/vincentng295/Magic_V2Ray/tree/c9034aa).

## Kết nối và định tuyến

- **TPROXY thử nghiệm** trong Root engine dùng `xt_TPROXY` và inbound `dokodemo-door`, giữ các quy tắc định tuyến và DNS. TUN vẫn là mặc định. Nếu kernel thiếu hỗ trợ, hãy chọn lại TUN.
- TPROXY áp dụng quy tắc chia sẻ mạng trên các giao diện AP, USB và Bluetooth PAN được phát hiện, cập nhật khi đổi mạng. Máy tự trả lời ICMP echo cho cả ứng dụng và máy khách hotspot. Kết quả ping này không đo độ trễ tới máy chủ thật.
- Khi không còn mạng vật lý, lưu lượng Xray trong chế độ root bị từ chối ngay để tránh đi nhầm vào VPN hoặc bảng định tuyến cũ.
- Outbound proxy có tùy chọn TCP Fast Open. Nhóm chính sách hỗ trợ failover theo thứ tự thành viên. Quy tắc process hoạt động độc lập với routeOnly. Outbound chặn chuyển sang freedom kết hợp quy tắc firewall.
- Tùy chọn SNI mồi gồm tên miền, phương pháp, số gói và TTL. Có low-ttl và decoy222 của pattNG. Để trống TTL để tự đo. Auto Spoof SNI dùng tên miền máy chủ khi khác SNI của node TLS tương thích. Fragment chuyển sang TCP final mask với giới hạn số lần cắt. Khi dùng decoy222, Fragment và TCP Fast Open không áp dụng cho kết nối đó.

## DNS và FakeDNS

- Hỗ trợ DNS-over-TLS. Preset DNS có Auto theo múi giờ, Global, China, Russia, Iran và Custom. Chọn Custom để dùng lại các danh sách riêng đã lưu. Có preset định tuyến theo quốc gia khi đặt lại quy tắc.
- Giữ kết quả DNS đã nhận nếu truy vấn khác hết thời gian chờ. Cấu hình thăm dò ghim IP của tên miền outbound.
- FakeDNS giữ sniffing cần thiết dù tắt sniffing chung. Ánh xạ tồn tại qua các lần khởi động lại Xray trong cùng phiên dịch vụ root hoặc VPN. Dừng dịch vụ sẽ xóa ánh xạ.

## Node và giao diện

- Nhấn giữ rồi kéo để đổi thứ tự node. Tải lại subscription vẫn giữ thứ tự. Link khác nhau có cùng hostname được giữ riêng. Đích định tuyến dùng ID subscription và node.
- Chế độ VPN không root lên lịch cập nhật theo giờ cho các subscription đã bật tự cập nhật. Android có thể trì hoãn tác vụ khi tiết kiệm pin hoặc mất mạng.
- Khôi phục sao lưu chờ ghi xong trước khi tải lại WebUI. Nhấn giữ thẻ và nút không còn chọn nhầm chữ. Vẫn sao chép được nội dung trong ô nhập và nhật ký.

Có thể cài đè bản chính thức từ v1.10.0. Nếu đang dùng v1.9.1 hoặc cũ hơn, hãy sao lưu cấu hình trước khi gỡ bản cũ do thay đổi khóa ký.
