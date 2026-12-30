GC V2Ray v1.12.2 (243) bổ sung hai thay đổi trên Android từ [Magic V2Ray v8.1.5](https://github.com/vincentng295/Magic_V2Ray/commit/b6b4617).

- **Hotspot ở chế độ root**. TPROXY và bpf2socks khôi phục đường phản hồi khi interface mất kết nối hoặc mất địa chỉ rồi trở lại với cùng dải mạng. TPROXY cũng giữ đường trả lời cho DNS qua IPv6 khi tắt lưu lượng IPv6 thông thường.
- **APK cập nhật**. Từ v1.12.2, khi tải bản mới trong ứng dụng, bạn có thể tìm APK đã xác minh tại **Bộ nhớ trong → Download** với tên `GC-V2Ray-<versionCode>.apk`. Tệp này vẫn còn sau khi cài. Android 10 trở lên không cần quyền ghi bộ nhớ. Trên Android 8–9, nếu bạn từ chối cấp quyền, ứng dụng vẫn có thể cài từ bản riêng đã xác minh.

Các bản sửa cho Android 8–9, TLS 1.3, thao tác Quay lại trong WebUI và Decoy đã có từ [v1.12.1](https://github.com/lemanhquyen20004/GC-V2RAY/releases/tag/gc-v2ray-v1.12.1). Xray-core giữ nguyên phiên bản 26.12.22.
