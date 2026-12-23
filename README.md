# Hiên

Launcher Android tiếng Việt: gọn, nhẹ, bố cục quen tay với người từng dùng Microsoft Launcher. Không quảng cáo, không thu thập dữ liệu.

![Màn hình chính, dock mở, bảng tin và ngăn ứng dụng](docs/man-hinh.png)

## Tải và cài

1. Trên điện thoại, chạm **[Tải Hien.apk](https://github.com/HongTrung213/hien-launcher/raw/main/tai-ve/Hien.apk)** (phiên bản 1.0.0, khoảng 460 KB).
2. Mở tệp vừa tải. Nếu máy hỏi, cho phép trình duyệt "Cài ứng dụng không rõ nguồn gốc".
3. Mở **Cài đặt Hiên** và chạm **Đặt làm màn hình chính**.

Cần Android 8.0 trở lên. Bản mới cài đè lên bản cũ, bố cục được giữ nguyên. Muốn quay về launcher cũ: vào Cài đặt máy, mục Ứng dụng mặc định, Ứng dụng màn hình chính.

## Có gì

- **Màn hình chính**: đồng hồ, ngày dương và âm lịch, thời tiết, tìm kiếm, tiện ích, thư mục, nhiều trang.
- **Dock hai nấc**: vuốt lên để thấy hàng ứng dụng thứ hai và các nút đèn pin, mạng, Bluetooth, âm lượng.
- **Ngăn ứng dụng**: xếp theo chữ cái, tìm không cần gõ dấu ("may anh" ra "Máy ảnh"), ẩn ứng dụng.
- **Bảng tin**: ứng dụng hay dùng, lịch, việc cần làm, ghi chú.
- **Tùy chỉnh**: sáng/tối, sáu màu nhấn, hình dạng và cỡ biểu tượng, số cột và hàng, khóa bố cục, sao lưu ra tệp.

## Để ổn định

- Bố cục ghi nguyên tử và luôn có bản dự phòng.
- Tiện ích của ứng dụng khác bị lỗi không kéo sập launcher.
- Sập ba lần trong hai phút thì tự vào chế độ an toàn, máy vẫn dùng được.

## Quyền

| Quyền | Để làm gì |
| --- | --- |
| Xem danh sách ứng dụng | Hiện và mở ứng dụng |
| Mạng | Tải thời tiết, chỉ khi bạn đã chọn thành phố |
| Lịch | Thẻ Lịch trong bảng tin, chỉ hỏi khi bạn bật |
| Mở bảng thông báo | Cử chỉ vuốt xuống |
| Yêu cầu gỡ ứng dụng | Mục "Gỡ cài đặt" (máy vẫn hỏi lại) |

## Tự build

Cần JDK 17 trở lên và Android SDK 36.

```
./gradlew assembleDebug        # bản thử
./gradlew testDebugUnitTest    # bài thử, ảnh màn hình nằm ở app/build/anh
./gradlew assembleRelease      # bản phát hành, cần keystore.properties
```

`keystore.properties` gồm `storeFile`, `storePassword`, `keyAlias`, `keyPassword`. Tệp này và khóa ký không nằm trong kho.

## Ghi nhận

Thời tiết: [Open-Meteo](https://open-meteo.com) (CC BY 4.0). Âm lịch: thuật toán của Hồ Ngọc Đức. Phông chữ: Be Vietnam Pro (OFL). Biểu tượng: Material Design Icons (Apache 2.0).

Hiên là dự án độc lập, không liên quan tới Microsoft.
