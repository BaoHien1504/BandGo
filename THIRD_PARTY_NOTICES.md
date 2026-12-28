# Thành phần của bên thứ ba / Third-party notices

BandGo phát hành theo **AGPL-3.0-or-later**.

| Thành phần | Dùng cho | Giấy phép |
|---|---|---|
| [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) | Giao thức Xiaomi trong `band/`: xác thực, mã hóa, gửi dữ liệu, cài mặt đồng hồ (viết lại bằng Kotlin, dựa trên mã của Gadgetbridge) | AGPL-3.0 |
| [vela-band-facekit](https://github.com/aadct/vela-band-facekit) | Định dạng file mặt đồng hồ trong `band/FacePacker.kt` | MIT (bên dưới) |
| AstroBox | Đối chiếu kích thước gói tin | Chỉ tham khảo |
| [MiWatchLuaWatchfaces](https://github.com/m0tral/MiWatchLuaWatchfaces) | Tham khảo cách gọi API Lua của band trong `assets/face/main.lua` | Kho không ghi giấy phép |
| AndroidX, Jetpack Compose, Material Icons, Kotlin | Giao diện và nền tảng | Apache-2.0 |
| Gradle Wrapper | Build | Apache-2.0 |
| [Be Vietnam Pro](https://github.com/bettergui/BeVietnamPro) | Phông chữ của trang web (`docs/web/`) | OFL-1.1 |

## Dữ liệu và dịch vụ

- Dữ liệu bản đồ, tốc độ, đường phố: © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), ODbL
- Ô bản đồ: [OpenFreeMap](https://openfreemap.org), lược đồ © [OpenMapTiles](https://openmaptiles.org)
- Tìm đường, tìm địa điểm: Valhalla (FOSSGIS), OSRM, Nominatim, Overpass; Vietmap và Goong nếu bạn nhập API Key
- 28 giao lộ có camera ở TP.HCM: theo danh sách đã đăng báo (Tuổi Trẻ, 20/11/2025), tọa độ từ OpenStreetMap
- Giao lộ có camera ở Hà Nội: theo danh sách Công an TP Hà Nội công bố (Tiền Phong, 02/04/2026)
- Giao lộ có camera ở Hải Phòng: theo danh sách Công an TP Hải Phòng công bố (Lao Động, 17/09/2025)
- Giao lộ có camera ở Đà Nẵng: theo các trang tổng hợp năm 2026, chưa có danh sách gốc của công an
- Camera trên Quốc lộ 51 (Phú Mỹ – Vũng Tàu): phạm vi theo báo chí (VTV, Thanh Niên, 12/04/2021); tên nút theo báo và trang tổng hợp, mới có 6 trong 18 nút; 6 ngã ghi "đèn tín hiệu" là ngã có đèn trên OpenStreetMap, chưa có nguồn xác nhận camera; tọa độ từ OpenStreetMap

Google Maps, Xiaomi, Mi Fitness, Vietmap và Goong là nhãn hiệu của chủ sở hữu tương ứng. BandGo không liên kết với họ.

## vela-band-facekit

```
MIT License

Copyright (c) 2026 aadct

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```
