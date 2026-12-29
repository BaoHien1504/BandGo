# BandGo

**Chỉ đường ngay trên Xiaomi Smart Band 9 Pro**, có bản đồ, tên đường và mũi tên rẽ. Mi Fitness vẫn dùng bình thường.

[Trang web](https://baohien1504.github.io/BandGo/) · [English](README.en.md) · [Tải về](../../releases/latest) · [Quyền riêng tư](PRIVACY.md) · [Báo lỗi](../../issues/new/choose)

![Ba màn hình của BandGo: Trang chính, Đang dẫn đường và Cài đặt](docs/man-hinh.png)

*Hình minh họa giao diện, có thể khác đôi chút trên máy thật.*

> [!WARNING]
> BandGo là dự án cá nhân, không thuộc Xiaomi hay Google. Chỉ mới thử trên **một chiếc Band 9 Pro bản quốc tế, firmware 2.1.59**. Tốc độ và camera chỉ để tham khảo: **luôn theo biển báo trên đường** và đừng thao tác khi đang lái xe.

## Có gì

- Tìm nơi đến và dẫn đường trong app cho xe máy, ô tô, hoặc nhận địa điểm chia sẻ từ Google Maps
- Lưu Nhà, Công ty và nơi hay đi, xuất ra file để chuyển sang máy khác
- Màn hình band có bản đồ, hoặc HUD gọn chỉ có mũi tên hay sơ đồ ngã rẽ (cả vòng xoay, ngã 5, 6, 7)
- Rung khi sắp rẽ, thời điểm báo theo tốc độ, chọn được 1–3 nhịp rung
- Biển giới hạn tốc độ và cảnh báo camera phạt nguội kèm số mét còn lại (TP.HCM, Hà Nội, Hải Phòng, Đà Nẵng, Quốc lộ 51 đoạn Phú Mỹ – Vũng Tàu)
- Chạy mô phỏng để thử trước khi đi
- Giao diện sáng và tối, tiếng Việt và tiếng Anh

## Cần gì

- Xiaomi Smart Band 9 Pro đã ghép với **Mi Fitness**
- Điện thoại Android 8.0 trở lên
- API Key [Vietmap](https://maps.vietmap.vn/) hoặc [Goong](https://goong.io) nếu muốn chỉ đường xe máy tốt hơn (không bắt buộc, có thể mất phí)

### Các band khác

| Band | Tình trạng |
|---|---|
| Band 9 Pro, bản quốc tế | Đã thử, chạy được |
| Band 9 Pro, bản Trung Quốc | Chưa thử. Cùng loại máy nên nhiều khả năng chạy |
| Band 10 Pro, Band 8 Pro | Chưa thử. Cùng màn hình 336×480 và có mặt đồng hồ Lua |
| Band 7 Pro và band màn hình viên thuốc (8, 9, 10) | Không hỗ trợ |

Nếu bạn thử trên band khác, [cho biết kết quả](../../issues/new/choose) nhé.

## Cài đặt

1. Tải `BandGo-x.y.z.apk` ở mục [Releases](../../releases/latest) rồi mở để cài.
2. Play Protect có thể chặn vì app xin quyền đọc thông báo. Khi đó cài từ máy tính: `adb install -r BandGo-x.y.z.apk`
3. Mở app và làm theo 4 bước: cấp quyền, chọn band, lấy khóa band, chọn dịch vụ bản đồ.

Bị kẹt ở bước nào thì xem [hướng dẫn kết nối lần đầu, có hình](https://baohien1504.github.io/BandGo/huong-dan.html).

**Khóa band** là mã riêng của chiếc band, app tự tìm trong file log của Mi Fitness. Trong app có hướng dẫn kèm hình. Tắt rồi bật lại Bluetooth, sau đó vào Mi Fitness → Hồ sơ → Giới thiệu ứng dụng này → bấm logo 10 lần → OK. File nằm trong `Download/wearablelog`.

> [!CAUTION]
> Đừng gửi khóa band hay file log Mi Fitness cho ai. File log còn có dữ liệu sức khỏe của bạn.

## Mi Fitness không đồng bộ được?

Band chỉ nối với một app tại một thời điểm. BandGo nối vài giây để gửi hình rồi ngắt, nhưng thỉnh thoảng Mi Fitness không tự nối lại. Xem cách sửa trong Cài đặt → Band → "Mi Fitness không đồng bộ?".

## Hoạt động thế nào

Firmware quốc tế không chạy được app của bên thứ ba: mở lên là band khởi động lại. Mặt đồng hồ viết bằng Lua thì chạy được. BandGo đóng gói mỗi chỉ dẫn thành một mặt đồng hồ, gửi qua Bluetooth rồi chọn nó. Đến nơi thì trả lại mặt đồng hồ cũ của bạn.

| Thư mục | Nội dung |
|---|---|
| `app/src/main/java/com/jun/bandnav/band/` | Giao thức band: xác thực, mã hóa, gửi file, đóng gói mặt đồng hồ |
| `app/src/main/java/com/jun/bandnav/` | Tìm đường, dẫn đường, vẽ bản đồ và HUD, các màn hình |
| `app/src/main/assets/face/main.lua` | Script chạy trên band |
| `app/src/main/assets/en.tsv` | Bản dịch tiếng Anh |

## Tự build

Cần JDK 17 và Android SDK 35.

```
./gradlew assembleRelease
```

File nằm ở `app/build/outputs/apk/release/`. Bản tự build ký bằng khóa debug, nên phải gỡ bản phát hành trước khi cài. Xem thêm [CONTRIBUTING.md](CONTRIBUTING.md).

## Giấy phép

Copyright © 2026 BaoHien1504

[AGPL-3.0-or-later](LICENSE). Bạn được dùng, sửa và chia sẻ; bản sửa khi phát hành cũng phải mở mã nguồn theo giấy phép này. Phần mềm được cung cấp nguyên trạng, không bảo hành.

### Tên và logo

Giấy phép trên áp dụng cho mã nguồn, không cấp quyền dùng tên **BandGo** và logo (theo mục 7(e) của AGPL-3.0).

- **Bản sửa đổi phải đổi tên và đổi logo**, đồng thời dùng mã ứng dụng (`applicationId`) khác và trỏ liên kết "Mã nguồn" tới kho của bạn.
- Bạn vẫn được ghi "dựa trên BandGo" và chia sẻ lại nguyên bản file APK chính thức.

Giao thức band dựa trên [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge). Dữ liệu bản đồ © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). Danh sách đầy đủ ở [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
