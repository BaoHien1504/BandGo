# Đóng góp / Contributing

Tiếng Việt hay tiếng Anh đều được. Vietnamese or English, both are welcome.

- **Báo lỗi:** dùng mẫu có sẵn. Không dán khóa band, API Key hay log Mi Fitness.
- **Sửa lớn:** mở issue trao đổi trước khi viết.
- **Build:** JDK 17 và Android SDK 35, chạy `./gradlew assembleRelease`. Không cần khóa ký; bản tự build ký bằng khóa debug nên phải gỡ bản phát hành trước khi cài.
- **Chữ hiển thị:** viết tiếng Việt thẳng trong mã, thêm bản tiếng Anh vào `app/src/main/assets/en.tsv` (hai cột cách nhau bằng Tab, chỗ chèn biến ghi `{}`, bên tiếng Anh ghi `{0}`, `{1}`). `python3 tools/i18n.py` liệt kê câu còn thiếu.
- **Thử band khác:** cho biết tên band, firmware và nhật ký BandGo.
- **Giấy phép:** gửi mã nghĩa là đồng ý phát hành theo AGPL-3.0-or-later.

---

- **Bugs:** use the issue form. Never paste auth keys, API keys or Mi Fitness logs.
- **Larger changes:** please open an issue first.
- **Build:** JDK 17 and Android SDK 35, `./gradlew assembleRelease`. No signing key needed; local builds use the debug key, so uninstall the released app first.
- **UI text:** Vietnamese lives in the code, English in `app/src/main/assets/en.tsv`. `python3 tools/i18n.py` lists missing strings.
- **License:** contributions are released under AGPL-3.0-or-later.
