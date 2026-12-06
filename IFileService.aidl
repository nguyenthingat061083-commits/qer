package com.example.ninjatools;

import android.os.ParcelFileDescriptor;

// Chạy trong tiến trình Shizuku (quyền shell) để đọc/ghi Android/data, Android/obb.
interface IFileService {
    void destroy() = 16777114; // bắt buộc theo Shizuku UserService

    String[] list(String path) = 1;      // mỗi dòng: d|f , số mục/dung lượng , mtime , quyền , tên
    String stat(String path) = 2;        // "d" thư mục, "f" tệp, "" không tồn tại
    boolean mkdirs(String path) = 3;
    boolean createFile(String path) = 4;
    boolean delete(String path) = 5;     // xoá đệ quy
    boolean rename(String from, String to) = 6;
    boolean copy(String from, String to) = 7; // chép đệ quy, không ghi đè
    ParcelFileDescriptor openRead(String path) = 8;
    ParcelFileDescriptor openWrite(String path) = 9;
}
