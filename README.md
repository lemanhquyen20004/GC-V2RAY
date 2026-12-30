<img src="app/src/main/res/drawable-nodpi/logo_badge.jpg" alt="Biểu tượng GC V2Ray" width="104">

# GC V2Ray

GC V2Ray chạy trên Android, Windows và Linux, dùng Xray để kết nối proxy, quản lý node và link sub, theo dõi lưu lượng và chia sẻ kết nối. Dự án do [lemanhquyen20004](https://github.com/lemanhquyen20004) duy trì.

## Tải APK

**Từ v1.10.0, GC V2Ray dùng khóa ký mới.** Nếu đang dùng v1.9.1 hoặc bản cũ hơn, hãy xuất cấu hình ra ngoài ứng dụng trước khi gỡ bản cũ. Cài bản mới rồi nhập lại cấu hình.

Chọn **ARM64** nếu điện thoại dùng CPU ARM 64 bit. Chọn **Universal** nếu bạn chưa rõ kiến trúc thiết bị.

<!-- latest-apk:start -->
**Bản mới nhất trên GitHub Releases · v1.12.1**

[**Tải APK ARM64**](https://github.com/lemanhquyen20004/GC-V2RAY/releases/download/gc-v2ray-v1.12.1/GC-V2Ray-v1.12.1-arm64-v8a.apk) · [**Tải APK Universal**](https://github.com/lemanhquyen20004/GC-V2RAY/releases/download/gc-v2ray-v1.12.1/GC-V2Ray-v1.12.1-universal.apk)

[Xem bản này](https://github.com/lemanhquyen20004/GC-V2RAY/releases/tag/gc-v2ray-v1.12.1) · [Các bản phát hành](https://github.com/lemanhquyen20004/GC-V2RAY/releases)
<!-- latest-apk:end -->

Các nút tải tự cập nhật theo các APK đã đăng trong GitHub Releases. [Xem mã nguồn mới nhất](https://github.com/lemanhquyen20004/GC-V2RAY/tree/main)

## Windows và Linux

- Tải bộ cài Windows x64 hoặc gói máy chủ Linux amd64 / arm64 từ [GitHub Releases](https://github.com/lemanhquyen20004/GC-V2RAY/releases/latest).
- Xem [hướng dẫn Windows và Linux](docs/vi/README.md#linux). Linux cần systemd, quyền root và TUN. Tải [install.sh](install.sh) rồi chạy `sudo sh install.sh install --local` để chỉ truy cập tại máy chủ hoặc qua SSH. Dùng `sudo mv2 status` để xem địa chỉ panel và `mv2 help` để xem các lệnh quản lý.
- **Nếu không có tùy chọn, trình cài mở panel HTTP trên mọi interface.** Trên mạng không tin cậy, hãy dùng `--local`, `--tls` hoặc VPN. Chỉ bật ghi nhớ mật khẩu trên trình duyệt cá nhân.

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

Mã nguồn tích hợp các thay đổi của Magic V2Ray v8.1.1, gồm hỗ trợ Android 17 và trang bộ nhớ 16 KB, định tuyến Xray theo UID riêng, điều khoản sử dụng và WebUI từ xa có đăng nhập. Có thể bật WebUI trong **Cài đặt → Mở WebUI qua mạng**. Tính năng dùng HTTP và tắt theo mặc định. [Điều khoản sử dụng](TERM.md)

- **Giao diện Neon Lime** có thanh điều hướng dưới để mở nhanh Trang chủ, Định tuyến, Lưu lượng và Phát Wi-Fi.
- **Quản lý node và link sub** theo nhóm. Bạn có thể nhập cấu hình, tải lại sub và xem dung lượng nhà cung cấp báo.
- **Thông báo kết nối** có hai chế độ thu gọn và mở rộng. Khi bật tùy chọn hiển thị lưu lượng, tốc độ tải lên và tải xuống nằm ở dòng đầu. Dung lượng gói lấy từ lần tải link sub gần nhất có số liệu của nhà cung cấp.
- **Cài đặt nhanh** cho phép bật hoặc tắt proxy ngay trong Trung tâm điều khiển Android.
- **Phát Wi-Fi và chia sẻ qua USB** cho thiết bị khác dùng kết nối proxy. Máy root có thể xem lưu lượng và giới hạn data tải lên theo thiết bị. Bạn có thể đặt số thiết bị tối đa nếu ROM hỗ trợ.

### Thiết lập và quản lý thiết bị phát Wi-Fi

Trong **Phát Wi-Fi → Thiết lập điểm phát Wi-Fi**, bạn có thể đổi tên mạng, mật khẩu, bảo mật, băng tần và chế độ ẩn SSID trên Android 11 trở lên khi ROM cho phép. Tắt điểm phát trước khi lưu. Nút **Mở cài đặt điểm phát của Android** dẫn tới các tùy chọn của điện thoại, gồm **Nhận dạng thiết bị** trên những ROM hỗ trợ.

Mục lưu lượng hiển thị tên thiết bị khi Android cung cấp. Dùng **Đổi tên thiết bị** để đặt một tên dễ nhớ cho MAC đó. Giới hạn data và chặn thiết bị áp dụng theo MAC.

### Tương thích khi phát Wi-Fi

Chế độ Root có đường định tuyến dự phòng khi ROM thiếu API chia sẻ mạng của Android. Khả năng hoạt động phụ thuộc vào ROM và kernel. Trên Android 8–10, đường dự phòng dùng giới hạn số thiết bị mặc định của Android.

Chế độ VPN có thể chia sẻ proxy qua Shizuku hoặc gỡ lỗi không dây trên Android 11 trở lên. Android 11–12 cần mô-đun chia sẻ mạng tương thích. Proxy cần chạy trước khi bật chia sẻ.

## Kênh Dev

Bản Dev hiển thị tên **vdev** và dùng để thử thay đổi của GC V2Ray. Sau khi cài APK Dev lần đầu, vào **Cài đặt → Cập nhật → Kiểm tra ngay**. Khi có bản mới, chọn **Cập nhật ngay** và xác nhận cài đặt trên Android. [Mở demo giao diện trên điện thoại](https://gc-v2ray-neon-mobile-demo.goodbison512.chatgpt.site)

Mỗi APK Dev có mã phiên bản nội bộ tăng dần. Bật **Tự động kiểm tra cập nhật** để app báo khi có APK Dev mới. GitHub Actions có thể build từ nhánh `dev` khi repo đã cấu hình khóa ký GC V2Ray theo biến bí mật của CI. CI kiểm tra chữ ký và đưa APK ARM64, Universal cùng thông tin cập nhật lên nhánh `dev-build`.

Để build và đăng Dev từ môi trường có khóa ký của GC V2Ray, chạy các lệnh sau tại gốc repo sau khi commit mã nguồn.

```sh
GC_DEV_VERSION_CODE=$(python3 .github/scripts/publish-dev.py next-code) || exit 1
export GC_DEV_VERSION_CODE
bash build.sh
python3 .github/scripts/publish-dev.py publish \
  --arm64 dist/*-arm64-v8a.apk \
  --universal dist/*-universal.apk \
  --notes 'Mô tả thay đổi cho bản Dev'
```

## Build từ mã nguồn

Cần JDK 17 trở lên, Gradle 9.4.1 trở lên, Android SDK Platform `android-37.0`, Android NDK r27 trở lên, cùng phiên bản Go ghi trong `core/xray-core/go.mod`. Đặt `ANDROID_HOME` và `ANDROID_NDK_HOME` trỏ đến SDK và NDK tương ứng.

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

## Engine root và tùy chọn mạng

- **Root** mặc định dùng TUN. Chọn bpf2socks để chuyển hướng TCP và UDP bằng eBPF. Nếu kernel không hỗ trợ hoặc cầu nối không khởi động được, engine dừng. Chọn lại TUN rồi khởi động lại. Thay đổi Exclude Apps cần khởi động lại engine. ICMP không đi qua proxy. Phát Wi-Fi dùng bộ lọc tc và chưa được kiểm thử rộng rãi.
- **TPROXY** (thử nghiệm) cần kernel có `xt_TPROXY`. Chọn **Root engine → TPROXY** để dùng các quy tắc DNS và định tuyến hiện tại. Máy tự trả lời ping, kể cả cho client phát Wi-Fi. Nếu kernel không hỗ trợ, hãy quay lại TUN.
- **Auto** ghim Xray vào giao diện mạng vật lý do Android cung cấp. Giá trị cũ **Auto (Workaround)** tự chuyển thành **Auto**. Khi không có mạng vật lý, kết nối của Xray sẽ thất bại ngay.
- IPv6 ULA decoy có thể dùng trong chế độ root. Kết nối IPv6 của Xray sẽ lỗi nếu mạng thiếu IPv6 gốc. WireGuard mặc định dùng noKernelTun.
- [Windows x64](desktop/README.md) dùng WebView2 và TUN. Bản cài đặt có trình điều khiển ở khay hệ thống, tùy chọn tự chạy, cập nhật subscription, quản lý dữ liệu địa lý, xem độ trễ và lưu lượng.

Tích hợp từ [Magic V2Ray v8.0](https://github.com/vincentng295/Magic_V2Ray/tree/c9034aa) và sử dụng [bpf2socks](https://github.com/Asterisk4Magisk/bpf2socks). Khi cập nhật mã nguồn, chạy `git submodule update --init --recursive` trước khi build.
