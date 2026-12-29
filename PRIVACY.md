# Quyền riêng tư

*Cập nhật: 24/12/2026 · [English below](#privacy)*

BandGo không có máy chủ riêng, không tài khoản, không quảng cáo, không công cụ đo lường. Người phát triển không nhận được dữ liệu nào của bạn, trừ khi bạn tự gửi.

## Dữ liệu ở lại trong điện thoại

- Khóa band (auth key), API Key Vietmap và Goong
- Nơi đã lưu, nơi gần đây, chuyến đang dở, cài đặt, ô bản đồ đã tải
- Nhật ký hoạt động

App loại các dữ liệu này khỏi sao lưu của Android. Khóa band và API Key được mã hóa (AES-256-GCM) bằng chìa nằm trong Android Keystore, nên chép file cài đặt sang máy khác cũng không đọc được. Máy nào Keystore bị lỗi thì khóa được lưu không mã hóa để app vẫn dùng được. Các dữ liệu còn lại không mã hóa thêm. Mã hóa này không chống được người đã chiếm quyền root trên chính điện thoại của bạn. Gỡ app là xóa hết, trừ các file bạn tự xuất.

Bạn có thể tự xuất nơi đã lưu ra file để chuyển máy. File chỉ có tên, địa chỉ và tọa độ các nơi đó, không có khóa hay nhật ký, nhưng không khóa bằng mật khẩu: đừng gửi cho người lạ.

## Dữ liệu gửi ra ngoài

BandGo gọi thẳng tới các dịch vụ dưới đây. Mỗi dịch vụ thấy nội dung yêu cầu và địa chỉ IP của bạn, theo chính sách riêng của họ.

| Khi nào | Gửi gì | Tới đâu |
|---|---|---|
| Tìm địa điểm | Chữ bạn gõ, vị trí hiện tại | Vietmap hoặc Goong (nếu bạn nhập API Key), dịch vụ Geocoder của Android, Nominatim (khi bạn bấm nút tìm) |
| Tìm đường, tính lại khi lệch đường | Vị trí hiện tại, nơi đến | Vietmap hoặc Goong, hoặc Valhalla và OSRM (máy chủ công cộng) |
| Vẽ bản đồ trên band | Khu vực quanh tuyến đường | OpenFreeMap, Overpass |
| Biển tốc độ, camera | Khu vực dọc tuyến đường | Overpass |
| Nhận liên kết chia sẻ từ Google Maps | Liên kết bạn chia sẻ | Google |
| Xem có bản mới, tối đa mỗi ngày một lần khi mở app (tắt được trong Cài đặt), hoặc khi bạn bấm Kiểm tra ngay | Không gửi gì về bạn | GitHub |

## Quyền Android

| Quyền | Dùng để |
|---|---|
| Vị trí, kể cả khi chạy nền | Dẫn đường khi màn hình tắt. Chỉ dùng trong lúc dẫn đường hoặc khi mở app |
| Bluetooth | Nối với band bạn đã ghép |
| Thông báo | Hiện trạng thái dẫn đường, làm band rung |
| Đọc thông báo (không bắt buộc) | Đọc chỉ dẫn từ thông báo của Google Maps. App bỏ qua thông báo của app khác |
| Vị trí mô phỏng | Chỉ dùng khi bạn chạy mô phỏng |

## Nhật ký

Nhật ký chỉ rời máy khi bạn bấm gửi hoặc chép. Mặc định tên nơi đến, tên đường và tọa độ được thay bằng `•••`. Phần che này dò theo mẫu chữ nên có thể sót: xem lại trước khi đăng công khai.

---

# Privacy

*Updated: 24 December 2026*

BandGo has no server, accounts, ads or analytics. The developer receives none of your data unless you send it yourself.

**Stays on your phone:** the band auth key, Vietmap and Goong API keys, saved places, recent places, unfinished trip, settings, cached map tiles and the activity log. They are excluded from Android backups. The band key and API keys are encrypted (AES-256-GCM) with a key held in the Android Keystore, so a copied settings file is useless on another device. If a phone's Keystore is broken, the keys are stored unencrypted so the app still works. The other data is not additionally encrypted. This does not protect against someone who has root access on your own phone. Uninstalling removes everything except files you exported yourself.

You can export your saved places to a file to move them to another phone. The file holds only their names, addresses and coordinates, never keys or logs, but it is not password protected, so do not send it to strangers.

**Leaves your phone**, sent directly to these services, which also see your IP address:

| When | What | Where |
|---|---|---|
| Searching places | Your text and current location | Vietmap or Goong (if you add an API key), Android's Geocoder, Nominatim (when you tap search) |
| Routing and rerouting | Current location and destination | Vietmap or Goong, or public Valhalla and OSRM servers |
| Drawing the band map | Area around the route | OpenFreeMap, Overpass |
| Speed limits and cameras | Area along the route | Overpass |
| Opening a shared Google Maps link | The link you shared | Google |
| Checking for a new version, at most once a day when you open the app (can be turned off in Settings), or when you tap Check now | Nothing about you | GitHub |

**Notification access** is optional and only used to read Google Maps directions; notifications from other apps are ignored. **Mock location** is only used while you run a simulation.

**Logs** leave the phone only when you send or copy them. Destinations, streets and coordinates are replaced with `•••` by default. This is pattern-based and can miss something, so check before posting publicly.
