<img src="app/src/main/res/drawable-nodpi/logo_badge.jpg" alt="Biểu tượng GC V2Ray" width="104">

# GC V2Ray

GC V2Ray là ứng dụng Android dùng Xray để kết nối proxy, quản lý node và link sub, theo dõi lưu lượng và chia sẻ kết nối. Dự án do [lemanhquyen20004](https://github.com/lemanhquyen20004) duy trì.

## Tải APK

Chọn **ARM64** nếu điện thoại dùng CPU ARM 64 bit. Chọn **Universal** nếu bạn chưa rõ kiến trúc thiết bị.

| Phiên bản | ARM64 | Universal |
| --- | --- | --- |
| [v1.3 trên GitHub Releases](https://github.com/lemanhquyen20004/GC-V2RAY/releases/tag/gc-v2ray-v1.3) | [Tải APK](https://github.com/lemanhquyen20004/GC-V2RAY/releases/download/gc-v2ray-v1.3/GC-V2Ray-v1.3-arm64-v8a.apk) | [Tải APK](https://github.com/lemanhquyen20004/GC-V2RAY/releases/download/gc-v2ray-v1.3/GC-V2Ray-v1.3-universal.apk) |
| [v1.4 để thử icon phím nhanh](https://github.com/lemanhquyen20004/GC-V2RAY/tree/gc-v2ray-v1.4-test-apk) | [Tải APK](https://raw.githubusercontent.com/lemanhquyen20004/GC-V2RAY/5c69c471e1103481c9f421840c9cb1c4ddded788/GC-V2Ray-v1.4-arm64-v8a.apk) | [Tải APK](https://raw.githubusercontent.com/lemanhquyen20004/GC-V2RAY/5c69c471e1103481c9f421840c9cb1c4ddded788/GC-V2Ray-v1.4-universal.apk) |

Bản thử v1.4 ở trên được build để kiểm tra icon **Cài đặt nhanh**. Phần định tuyến Wi-Fi dự phòng và thiết kế thông báo mới có trong mã nguồn nhánh [`main`](https://github.com/lemanhquyen20004/GC-V2RAY/tree/main).

## Giao diện GC V2Ray

![Ba màn hình GC V2Ray v1.4 gồm Trang chủ, Lưu lượng và Phát Wi-Fi](docs/images/screenshot_1.jpg)

Ảnh chụp giao diện GC V2Ray với dữ liệu mẫu.

## Cài đặt

Ứng dụng hỗ trợ Android 8.0 trở lên. Cài APK, mở **GC V2Ray**, rồi chọn chế độ phù hợp với thiết bị.

| Chế độ | Cách dùng |
| --- | --- |
| **VPN** | Dùng trên máy chưa root. Cấp quyền tạo kết nối VPN khi Android yêu cầu. |
| **Root** | Dùng trên máy có Magisk, KernelSU hoặc APatch. Cấp quyền root để ứng dụng kiểm tra và cài module định tuyến. |

Sau khi chọn chế độ, dán link sub hoặc cấu hình proxy, chọn node rồi bật kết nối. Nếu quản lý module trực tiếp từ Magisk, KernelSU hoặc APatch, bạn có thể đổi đuôi APK thành `.zip` và cài từ mục **Modules**.

## Tính năng trên nhánh main

- **Giao diện Neon Lime** có thanh điều hướng dưới để mở nhanh Trang chủ, Định tuyến, Lưu lượng và Phát Wi-Fi.
- **Quản lý node và link sub** theo nhóm. Bạn có thể nhập cấu hình, tải lại sub và xem dung lượng nhà cung cấp báo.
- **Thông báo kết nối** có hai chế độ thu gọn và mở rộng. Khi bật tùy chọn hiển thị lưu lượng, tốc độ tải lên và tải xuống nằm ở dòng đầu. Dung lượng gói lấy từ lần tải link sub gần nhất có số liệu của nhà cung cấp.
- **Cài đặt nhanh** cho phép bật hoặc tắt proxy ngay trong Trung tâm điều khiển Android.
- **Phát Wi-Fi và chia sẻ qua USB** cho thiết bị khác dùng kết nối proxy. Máy root có thể xem lưu lượng và giới hạn data tải lên theo thiết bị. Bạn có thể đặt số thiết bị tối đa nếu ROM hỗ trợ.

### Tương thích khi phát Wi-Fi

Chế độ Root có đường định tuyến dự phòng khi ROM thiếu API chia sẻ mạng của Android. Khả năng hoạt động phụ thuộc vào ROM và kernel. Trên Android 8–10, đường dự phòng dùng giới hạn số thiết bị mặc định của Android.

Chế độ VPN có thể chia sẻ proxy qua Shizuku hoặc gỡ lỗi không dây trên Android 11 trở lên. Android 11–12 cần mô-đun chia sẻ mạng tương thích. Proxy cần chạy trước khi bật chia sẻ.

## Build từ mã nguồn

Cần JDK 17 trở lên, Gradle 8.9, Android SDK Platform 35 và Build Tools 35.0.0, Android NDK, cùng phiên bản Go ghi trong `core/xray-core/go.mod`. Đặt `ANDROID_HOME` và `ANDROID_NDK_HOME` trỏ đến SDK và NDK tương ứng.

```sh
git clone --recurse-submodules https://github.com/lemanhquyen20004/GC-V2RAY.git
cd GC-V2RAY
bash build.sh
```

APK nằm trong thư mục `dist/`. Tài liệu tích hợp node, deep link và điều khiển kết nối có trong [API tiếng Việt](docs/vi/API.md) và [API tiếng Anh](docs/API.md).

## Góp ý

Khi báo lỗi, bạn có thể ghi mẫu máy, phiên bản Android hoặc ROM, chế độ Root hay VPN, và thông báo lỗi trong app. [Báo lỗi trên GitHub](https://github.com/lemanhquyen20004/GC-V2RAY/issues)

## Ghi công và giấy phép

GC V2Ray phát triển từ Magic V2Ray của HuskyDG, vincentng295 và các cộng tác viên, dùng Xray-core làm lõi proxy. [Magic V2Ray](https://github.com/vincentng295/Magic_V2Ray) · [Xray-core](https://github.com/XTLS/Xray-core)

Mã nguồn được phân phối theo GNU GPL v3.0. [Giấy phép](LICENSE) · [Bản quyền và ghi công](COPYRIGHT.md)
