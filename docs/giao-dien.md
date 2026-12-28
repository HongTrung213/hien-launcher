# Quy tắc giao diện của Hiên

Từ bản 2.0, Hiên theo kiểu Material 3 Expressive: phân lớp bằng sắc độ thay cho bóng đổ, khối bo lớn, chuyển động ngắn. Mọi giá trị nằm trong `Ui.kt`; màn hình mới chỉ dùng lại, không tự đặt số riêng.

## Màu

- Màu nhấn lấy từ hình nền, hoặc một trong sáu màu cố định. Mọi sắc xám đều pha theo màu nhấn.
- Ba bậc nền: `ground` (nền trang), `card` (thẻ), `field` (ô nhập, rãnh).
- `soft` và `onSoft` là cặp dành cho huy hiệu, nút phụ và mục đang chọn.
- `tone()` cho màu của từng nhóm chức năng: hình thức (tím), bố cục (lam), hằng ngày (ngọc), giao tiếp (hồng), chăm sóc máy (cam), xóa (đỏ).
- Chữ đạt tối thiểu 4,5:1 trên cả ba bậc nền, ở mọi màu nhấn, cả sáng lẫn tối. Có bài thử canh việc này.

## Chữ

Be Vietnam Pro. Các cỡ: 12, 14, 16, 18, 22, 28 (và số lớn của đồng hồ, nhiệt độ). Cỡ chữ dưới biểu tượng do người dùng chọn.

## Hình khối

| Tên | Bo góc | Dùng cho |
| --- | --- | --- |
| `SHEET` | 28 | tấm trượt, hộp thoại |
| `CARD` | 24 | thẻ, nhóm cài đặt |
| `INNER` | 16 | khối trong thẻ, ô nhập |
| `SMALL` | 12 | chi tiết nhỏ |
| `PILL` | tròn hết | nút, ô tìm kiếm |

Trong một nhóm, các dòng cách nhau 3dp, chỗ giáp nhau bo 5dp. Biểu tượng chức năng nằm trong ô vuông bo góc, cùng dáng với biểu tượng ứng dụng. Nút bật tắt: tắt thì tròn và xám, bật thì vuông bo và có màu, nên không chỉ dựa vào màu.

## Thao tác

- Vùng chạm từ 48dp, trong cài đặt không dòng nào thấp hơn 44dp.
- Mỗi hộp chỉ có một nút tô đặc. Việc không lấy lại được thì nút đỏ.
- Chạm vào thì lún nhẹ trong 90ms. Hiện ra 240ms, biến mất 150ms.
