Bản vá cho GC V2Ray v1.11.0, dựa trên [Magic V2Ray v8.0.1](https://github.com/vincentng295/Magic_V2Ray/commit/bc2b12f). Giữ Xray-core v26.12.22.

- Khi tắt IPv6 ở chế độ VPN, ứng dụng không thêm địa chỉ, route hoặc DNS IPv6 vào VpnService. Android chặn IPv6 cho các ứng dụng đi qua VPN.
- Trong trình sửa quy tắc định tuyến, chọn **drop** bên cạnh proxy, direct và block để chặn im lặng. Outbound freedom dùng firewall với độ trễ bằng 0, không gửi phản hồi HTTP và không ghi log firewall. **block** vẫn giữ phản hồi HTTP khi có thể.
- Quy tắc chặn IPv6 của Xray dùng drop cho VPN, cầu nối hotspot, bpf2socks và TPROXY. Cấu hình cũ được bổ sung đích chặn khi chạy VPN nếu cần.

Có thể cài đè v1.11.0. Sau khi cập nhật, hãy ngắt và kết nối lại VPN để áp dụng cấu hình mới.
