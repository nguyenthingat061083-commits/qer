# NinjaTools (bản viết lại cho Android)

Dự án Kotlin + Jetpack Compose, lấy cảm hứng giao diện/tính năng từ một ứng dụng quản lý file/patch trên iOS,
viết lại hoàn toàn bằng API công khai của Android. Không chứa và không dùng bất kỳ đoạn exploit/kernel nào.

## Các tab
- **Files** (giao diện kiểu Filza, cần cấp quyền "Quản lý tất cả tệp"):
  thanh đường dẫn bấm được từng cấp, bấm biểu tượng bút chì để gõ đường dẫn; mỗi dòng hiện số mục/dung lượng,
  ngày sửa, quyền `drwxr-xr-x` và nút (i) xem thuộc tính; thanh công cụ dưới cùng gồm Lên / Home / Yêu thích / Tìm / Chọn / Thêm.
  Bấm "Chọn" (hoặc nhấn giữ một dòng) để chọn nhiều → Chép / Cắt / Xoá / Đổi tên / Chia sẻ; Dán hỏi Thay thế / Giữ cả hai / Bỏ qua
  khi trùng tên, và có "Thay bằng file đã chép". Mở file text/JSON/plist (kể cả plist nhị phân) để sửa, mỗi lần Lưu tự tạo bản sao lưu.
  **Android/data và Android/obb**: dùng Shizuku. Cài app Shizuku, khởi động (Wireless debugging hoặc root), mở Files → Android/data
  → bấm "Cấp quyền Shizuku". Sau đó xem/chép/dán/xoá/đổi tên/sửa file trong các thư mục này như thường (file trong đó không "Mở bằng"/"Chia sẻ"
  được, hãy chép ra Download trước). `/data/data` của app khác vẫn cần root.
- **Backups**: xem lại các bản sao lưu, khôi phục về đúng vị trí gốc hoặc xoá.
- **Wallpaper**: chọn ảnh và đặt làm hình nền màn hình chính / khoá máy.
- **Repo**: nhập link một file JSON (mảng các mục `name`, `description`, `url`), tải danh sách rồi tải từng mục
  về thư mục bạn chọn. File `sample-repo.json` ở gốc repo là ví dụ định dạng.

## Build APK
Đẩy toàn bộ thư mục này (gồm cả `.github/workflows/build.yml`) lên một repo GitHub rồi mở tab **Actions**,
job "Build APK" sẽ tạo file `app-debug.apk` làm artifact để tải về cài thử.
Hoặc mở bằng Android Studio và chọn Build → Build APK(s).

## Giới hạn
- Không có root nên không vào được dữ liệu riêng của app khác (`/data/data`), và Android 11+ chặn `Android/data`
  với app thường — đây là giới hạn hệ thống, không phải lỗi.
- Repo marketplace chỉ tải file, không tự cài đặt (app Android không cho một app tự ghi đè app khác).
