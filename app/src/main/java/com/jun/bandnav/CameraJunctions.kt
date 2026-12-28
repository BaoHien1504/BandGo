package com.jun.bandnav

/**
 * Giao lộ có camera phạt nguội ngoài TP.HCM, ghi bằng tên các đường gặp nhau (không cần tọa độ).
 * Tuyến đi qua chỗ có từ hai đường trong cùng một dòng thì báo.
 *
 * Hà Nội: danh sách Công an TP Hà Nội công bố 01/04/2026 (đợt 1 đang chạy từ 13/12/2025, đợt 2 từ 01/07/2026).
 * Hải Phòng: danh sách Công an TP Hải Phòng công bố (Lao Động, 17/09/2025), bỏ cổng KCN VSIP và ba điểm đo tốc độ.
 * Đà Nẵng: các bản tổng hợp đã đăng năm 2026, chưa có danh sách gốc của công an.
 * Bỏ các chỗ chỉ ghi số km, cổng cơ quan hoặc tên khu đô thị vì không xác định được vị trí.
 * "A = B": một đường có nhiều cách ghi tên.
 */
object CameraJunctions {
    /** Một giao lộ: mỗi phần tử là một đường (các cách ghi tên của nó). */
    class Junction(val label: String, val roads: List<Set<String>>) {
        /** Đường số mấy trong giao lộ, -1 = không phải. */
        fun roadOf(key: String) = roads.indexOfFirst { key in it }
    }

    class City(private val s: Double, private val w: Double, private val n: Double, private val e: Double, text: String) {
        fun has(p: LatLon) = p.lat in s..n && p.lon in w..e
        val list: List<Junction> = text.trimIndent().lines().filter { it.isNotBlank() }.map { line ->
            val roads = line.split(" - ").map { r -> r.split(" = ").map { it.trim() } }
            Junction(roads.take(2).joinToString(" – ") { it[0] }, roads.map { r -> r.map { CameraRoads.key(it) }.toSet() })
        }
        val byRoad: Map<String, List<Junction>> = HashMap<String, ArrayList<Junction>>().also { m ->
            for (j in list) for (r in j.roads) for (k in r) m.getOrPut(k) { ArrayList() }.add(j)
        }
    }

    val CITIES by lazy { listOf(City(20.80, 105.28, 21.40, 106.02, HA_NOI), City(15.93, 107.95, 16.22, 108.35, DA_NANG), City(20.70, 106.55, 20.95, 106.80, HAI_PHONG)) }

    /** Đường ngang trong khoảng này (m) quanh tuyến thì coi là gặp nhau. */
    private const val NEAR = 30.0
    /** Tuyến phải chạy trên một đường của giao lộ trong chừng này điểm trước hoặc sau (giữa giao lộ lớn hay mất tên đường). */
    private const val REACH = 5
    /** Gặp lại cùng giao lộ xa hơn chừng này điểm là một lần đi qua khác. */
    private const val AGAIN = 20

    /**
     * Các giao lộ có camera trên tuyến: (quãng, tên). [names]: tên đường đang chạy ở từng điểm, cách nhau [step] mét.
     * Có bản đồ thì xét đường ngang quanh tuyến; chưa có thì chỉ biết các chỗ rẽ từ đường này sang đường kia.
     */
    fun along(names: Array<String?>, step: Double, at: (Int) -> LatLon, waysAt: (LatLon) -> List<SignWay>): List<Pair<Double, String>> {
        if (names.isEmpty()) return emptyList()
        val keys = Array(names.size) { i -> names[i]?.split(" / ")?.map { CameraRoads.key(it) }?.filter { it.isNotBlank() } ?: emptyList() }
        class Hit(val i: Int, val off: Double)
        val hits = LinkedHashMap<Junction, ArrayList<Hit>>()
        for (i in names.indices) {
            val p = at(i)
            val city = CITIES.firstOrNull { it.has(p) } ?: continue
            val around = maxOf(0, i - REACH)..minOf(names.size - 1, i + REACH)
            val mine = around.flatMap { keys[it] }.distinct()
            // Chỉ các giao lộ của đường đang chạy: phần lớn quãng đường không phải tính gì thêm
            val cand = mine.flatMap { city.byRoad[it] ?: emptyList() }.distinct()
            if (cand.isEmpty()) continue
            val cross = HashMap<String, Double>()
            for (w in waysAt(p)) {
                if (w.name.isBlank()) continue
                val k = CameraRoads.key(w.name)
                if (cand.none { it.roadOf(k) >= 0 }) continue
                val d = distance(p, w.points)
                if (d <= NEAR && d < (cross[k] ?: Double.MAX_VALUE)) cross[k] = d
            }
            // Chỗ rẽ: trước và sau điểm này là hai đường khác nhau
            val turn = i > 0 && keys[i] != keys[i - 1]
            for (j in cand) {
                val on = mine.map { j.roadOf(it) }.filter { it >= 0 }.toSet()
                val off = cross.entries.filter { e -> j.roadOf(e.key).let { r -> r >= 0 && on.any { it != r } } }.minOfOrNull { it.value }
                    ?: if (turn && keys[i].any { a -> keys[i - 1].any { b -> val x = j.roadOf(a); val y = j.roadOf(b); x >= 0 && y >= 0 && x != y } }) 0.0 else continue
                hits.getOrPut(j) { ArrayList() }.add(Hit(i, off))
            }
        }
        val out = ArrayList<Pair<Double, String>>()
        for ((j, l) in hits) {
            var from = 0
            for (n in 1..l.size) if (n == l.size || l[n].i - l[n - 1].i > AGAIN) {
                out += l.subList(from, n).minBy { it.off }.i * step to j.label
                from = n
            }
        }
        return out.sortedBy { it.first }
    }

    private fun distance(p: LatLon, line: List<LatLon>): Double {
        var best = Double.MAX_VALUE
        for (i in 0 until line.size - 1) {
            val (ax, ay) = Geo.toLocal(p, line[i])
            val (bx, by) = Geo.toLocal(p, line[i + 1])
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val u = if (len2 < 0.01) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
            best = minOf(best, kotlin.math.hypot(ax + dx * u, ay + dy * u))
        }
        return best
    }

    private const val HA_NOI = """
        Hàng Khay - Bà Triệu
        Tràng Thi - Quang Trung
        Tràng Thi - Quán Sứ
        Hai Bà Trưng - Phan Bội Châu
        Hai Bà Trưng - Quang Trung
        Hai Bà Trưng - Bà Triệu
        Hai Bà Trưng - Hàng Bài
        Hai Bà Trưng - Ngô Quyền
        Hai Bà Trưng - Phan Chu Trinh
        Hai Bà Trưng - Đặng Thái Thân
        Quán Sứ - Thợ Nhuộm
        Lý Thường Kiệt - Phan Bội Châu
        Lý Thường Kiệt - Quán Sứ
        Lý Thường Kiệt - Dã Tượng
        Lý Thường Kiệt - Quang Trung
        Quang Trung - Thợ Nhuộm
        Trần Hưng Đạo - Quang Trung
        Nguyễn Du - Quang Trung
        Lý Thường Kiệt - Bà Triệu
        Trần Hưng Đạo - Bà Triệu
        Bà Triệu - Nguyễn Du
        Bà Triệu - Trần Nhân Tông
        Bà Triệu - Tuệ Tĩnh
        Bà Triệu - Tô Hiến Thành
        Bà Triệu - Đoàn Trần Nghiệp
        Bà Triệu - Lê Đại Hành
        Phố Huế - Tô Hiến Thành
        Phố Huế - Tuệ Tĩnh
        Phố Huế - Trần Xuân Soạn
        Phố Huế - Nguyễn Du
        Hàng Bài - Hàm Long
        Trần Hưng Đạo - Hàng Bài
        Lý Thường Kiệt - Hàng Bài
        Tràng Tiền - Hàng Bài
        Tràng Tiền - Ngô Quyền
        Lý Thường Kiệt - Ngô Quyền
        Trần Hưng Đạo - Ngô Quyền
        Ngô Quyền - Hàm Long
        Ngô Thì Nhậm - Lê Văn Hưu
        Ngô Thì Nhậm - Trần Xuân Soạn
        Ngô Thì Nhậm - Hòa Mã
        Lý Thường Kiệt - Phan Chu Trinh
        Trần Hưng Đạo - Phan Chu Trinh
        Lò Đúc - Phan Chu Trinh
        Lò Đúc - Hòa Mã
        Lò Đúc - Nguyễn Công Trứ
        Lò Đúc - Yec Xanh = Yecxanh = Yersin = Y Éc Xanh = Yéc Xanh
        Hàng Đậu - Trần Nhật Duật
        Hàng Giấy - Hàng Đậu
        Phan Đình Phùng - Hàng Cót
        Phan Đình Phùng - Cửa Bắc
        Hoàng Diệu - Phan Đình Phùng
        Quán Thánh - Thanh Niên
        Quán Thánh - Nguyễn Biểu
        Quán Thánh - Cửa Bắc
        Quán Thánh - Hàng Bún
        Điện Biên Phủ - Hoàng Diệu
        Trần Phú - Hoàng Diệu
        Hùng Vương - Lê Hồng Phong
        Hùng Vương - Trần Phú
        Hùng Vương - Nguyễn Thái Học
        Nguyễn Thái Học - Trịnh Hoài Đức
        Trần Phú - Sơn Tây - Lê Trực
        Chu Văn An - Trần Phú
        Chu Văn An - Lê Hồng Phong
        Đội Cấn - Ngọc Hà
        Nguyễn Thái Học - Tôn Đức Thắng
        Tôn Đức Thắng - Cát Linh
        Núi Trúc - Kim Mã
        Kim Mã - Ngọc Khánh - Vạn Bảo
        Đào Tấn - Liễu Giai
        Nguyễn Khánh Toàn - Dương Quảng Hàm
        Nguyễn Văn Huyên - Nguyễn Khánh Toàn
        Âu Cơ - Nghi Tàm - Xuân Diệu
        Thanh Niên - Yên Phụ
        Yên Phụ - Cửa Bắc
        Yên Phụ - Hàng Than
        Hàm Tử Quan - Trần Quang Khải
        Trần Quang Khải - Chương Dương Độ
        Tràng Tiền - Trần Quang Khải
        Nguyễn Khoái - Vạn Kiếp = Dốc Vạn Kiếp
        Trần Hưng Đạo - Lê Thánh Tông
        Trần Hưng Đạo - Phan Huy Chú
        Lương Yên - Trần Khánh Dư
        Nguyễn Khoái - Lãng Yên
        Trần Khát Chân - Lò Đúc
        Trần Khát Chân - Võ Thị Sáu
        Bạch Mai - Đại Cồ Việt - Trần Khát Chân - Phố Huế
        Đại Cồ Việt - Nguyễn Đình Chiểu
        Đại Cồ Việt - Hoa Lư
        Phạm Ngọc Thạch - Xã Đàn
        Xã Đàn - Nam Đồng
        Xã Đàn = Ô Chợ Dừa - Tôn Đức Thắng - Nguyễn Lương Bằng - Khâm Thiên - La Thành = Đê La Thành
        Lê Duẩn - Lý Thường Kiệt
        Lê Duẩn - Nguyễn Du
        Trần Nhân Tông - Lê Duẩn
        Giải Phóng - Trường Chinh
        Giải Phóng - Tương Mai
        Giải Phóng - Trương Định
        Liễu Giai - Đội Cấn
        Phan Kế Bính - Liễu Giai
        Liễu Giai - Kim Mã
        Nguyễn Chí Thanh - La Thành = Đê La Thành
        Nguyễn Chí Thanh - Chùa Láng
        Huỳnh Thúc Kháng - Nguyễn Chí Thanh
        Nguyễn Khang - Trần Duy Hưng
        Trần Duy Hưng - Hoàng Đạo Thúy
        Trần Duy Hưng - Hoàng Minh Giám
        Giảng Võ - Cát Linh
        Giảng Võ - Trần Huy Liệu
        Giảng Võ - Láng Hạ - La Thành = Đê La Thành
        Láng Hạ - Thái Hà
        Láng Hạ - Hoàng Ngọc Phách - Thái Thịnh
        Láng Hạ - Láng
        Lê Văn Lương - Hoàng Đạo Thúy
        Lê Văn Lương - Nguyễn Tuân - Hoàng Minh Giám
        Xã Đàn = Ô Chợ Dừa - Hoàng Cầu
        La Thành = Đê La Thành - Hoàng Cầu
        Tây Sơn - Hồ Đắc Di
        Tây Sơn - Thái Thịnh
        Phạm Ngọc Thạch - Lương Định Của = Lương Đình Của
        Thái Hà - Chùa Bộc
        Thái Hà - Yên Lãng
        Huỳnh Thúc Kháng - Nguyên Hồng
        Trường Chinh - Tôn Thất Tùng
        Đại La - Trần Đại Nghĩa
        Bạch Mai - Đại La
        Minh Khai - Tam Trinh
        Đàm Quang Trung - Tư Đình
        Thạch Bàn - Cổ Linh
        Nguyễn Văn Cừ - Nguyễn Sơn
        Nguyễn Văn Cừ - Ngọc Lâm
        Trường Sa - Xuân Canh
        Võ Chí Công - Nguyễn Hoàng Tôn
        Võ Chí Công - Xuân La
        Đào Tấn - Bưởi
        Cầu Giấy - Láng - Bưởi - Kim Mã
        Nguyễn Chí Thanh - Láng
        Láng - Yên Lãng
        Nguyễn Trãi - Tây Sơn - Láng - Trường Chinh
        Lạc Long Quân - Thụy Khuê
        Lạc Long Quân - Hoàng Hoa Thám - Bưởi
        Hoàng Quốc Việt - Nguyễn Văn Huyên
        Nghĩa Tân - Hoàng Quốc Việt
        Hoàng Quốc Việt - Nguyễn Phong Sắc
        Hoàng Quốc Việt - Phạm Tuấn Tài
        Trần Đăng Ninh - Nguyễn Phong Sắc
        Cầu Giấy - Trần Đăng Ninh
        Cầu Giấy - Trần Quý Kiên
        Xuân Thủy - Nguyễn Phong Sắc
        Xuân Thủy - Phạm Hùng - Hồ Tùng Mậu - Phạm Văn Đồng
        Lê Đức Thọ - Hồ Tùng Mậu - Trần Vỹ
        Lê Đức Thọ - Hàm Nghi
        Nguyễn Trãi - Cự Lộc
        Nguyễn Trãi - Khuất Duy Tiến - Nguyễn Xiển
        Trần Phú - Nguyễn Văn Lộc
        Nguyễn Khuyến - Trần Phú
        Phùng Hưng - Trần Phú
        Phạm Văn Đồng - Hoàng Quốc Việt
        Phạm Hùng - Tôn Thất Thuyết
        Phạm Hùng - Mễ Trì
        Phạm Hùng - Trần Duy Hưng
        Lê Văn Lương - Khuất Duy Tiến
        Nguyễn Xiển - Chu Văn An
        Nguyễn Hữu Thọ - Nghiêm Xuân Yêm
        Phạm Văn Đồng - Xuân Đỉnh
        Quốc lộ 2 - Võ Văn Kiệt
        Lê Duẩn - Nguyễn Thái Học
        Cửa Bắc - Nguyễn Trường Tộ
        Huỳnh Văn Nghệ - Nguyễn Lam
        Đoàn Khuê - Đào Văn Tập
        Vũ Xuân Thiều - Phúc Lợi
        Cát Linh - Trịnh Hoài Đức
        Cầu Diễn - Văn Tiến Dũng
        Tô Hiệu - Nguyễn Phong Sắc
        Hoàng Minh Giám - Nguyễn Thị Thập
        Trần Thái Tông - Duy Tân
        Phan Văn Trường - Trần Quốc Hoàn
        Nguyễn Văn Huyên - Tô Hiệu
        Trung Kính - Dương Đình Nghệ - Phạm Văn Bạch
        Vũ Phạm Hàm - Trung Kính
        Nguyễn Chánh - Mạc Thái Tổ
        Nguyễn Thị Thập - Hoàng Đạo Thúy
        Dương Đình Nghệ - Nguyễn Chánh
        Hoàng Đạo Thúy - Hoàng Ngân
        Nguyễn Chánh - Tú Mỡ
        Nguyễn Quốc Trị - Mạc Thái Tông
        Nguyễn Quốc Trị - Nguyễn Chánh
        Hoàng Sa - Vân Trì
        Điện Biên Phủ - Trần Phú
        Hồng Tiến - Lâm Hạ
        Nguyễn Cao Luyện - Trần Văn Trà
        Lương Định Của = Lương Đình Của - Phương Mai
        Lưu Khánh Đàm - Bùi Thiện Ngộ
        Yên Lãng - Thái Thịnh
        Hoàng Cầu - Mai Anh Tuấn
        Võ Văn Dũng - Hoàng Cầu
        Quang Trung - Chu Văn An
        Phùng Hưng - Tô Hiệu
        Tô Hiệu - Lê Lợi
        Tô Hiệu - Bà Triệu
        Quang Trung - Ngô Thì Nhậm
        Quang Trung - Văn La
        Quang Trung - Lê Trọng Tấn
        Quang Trung - Ba La
        Tố Hữu - Vạn Phúc
        Phúc La - Cầu Bươu
        Tố Hữu - Dương Nội
        Tố Hữu - Lê Trọng Tấn
        Văn Phú - Hà Cầu
        Lê Duẩn - Khâm Thiên
        Nguyễn Du - Trần Bình Trọng
        Trần Nhân Tông - Trần Bình Trọng
        Bạch Mai - Lê Thanh Nghị
        Lê Thanh Nghị - Tạ Quang Bửu
        Yết Kiêu - Nguyễn Du
        Giải Phóng - Phương Mai
        Lê Thanh Nghị - Trần Đại Nghĩa
        Minh Khai - Nguyễn Khoái
        Minh Khai - Lạc Trung
        Thanh Nhàn - Võ Thị Sáu
        Bạch Mai - Hồng Mai
        Hai Bà Trưng - Lê Duẩn
        Hàng Gai - Lương Văn Can
        Hàng Đường - Hàng Chiếu
        Hàng Buồm - Hàng Ngang
        Hàng Đào - Hàng Bạc
        Lương Văn Can - Hàng Bồ
        Hàng Bông - Quán Sứ
        Hàng Bông - Phủ Doãn
        Trần Nguyên Hãn - Lý Thái Tổ
        Hàng Thùng - Nguyễn Hữu Huân
        Lò Sũ - Lý Thái Tổ
        Lò Sũ - Hàng Vôi
        Hàng Gai - Hàng Trống
        Hàng Bông - Lý Quốc Sư
        Trần Nhật Duật - Hàng Muối
        Trần Quang Khải - Lò Sũ - Hàm Tử Quan
        Hàng Tre - Hàng Thùng
        Thanh Nhàn - Kim Ngưu
        Tam Trinh - Đền Lừ
        Giải Phóng - Pháp Vân
        Giải Phóng - Nguyễn Hữu Thọ
        Trương Định - Đền Lừ - Tân Mai
        Nguyễn Văn Linh - Việt Hưng
        Ngô Gia Tự - Đức Giang
        Ngô Gia Tự - Nguyễn Cao Luyện
        Ngô Gia Tự - Vũ Đức Thận = Vũ Đức Thuận
        Đoàn Khuê - Việt Hưng
        Xuân Quan - Cổ Linh - Lâm Du
        Vạn Hạnh - Đoàn Khuê
        Vạn Hạnh - Nguyễn Cao Luyện
        Đoàn Khuê - Nguyễn Cao Luyện
        Nguyễn Lam - Chu Huy Mân
        Lưu Khánh Đàm - Phúc Lợi - Mai Chí Thọ
        Đặng Vũ Hỷ - Thanh Am
        Tố Hữu - Lương Thế Vinh
        Tố Hữu - Trung Văn
        Lê Quang Đạo - Đại lộ Thăng Long
        Nguyễn Hoàng - Trần Bình
        Nguyễn Cơ Thạch - Lưu Hữu Phước
        Nguyễn Cơ Thạch - Hàm Nghi
        Nguyễn Cơ Thạch - Trần Hữu Dực
        Mễ Trì - Vũ Quỳnh
        Hồ Tùng Mậu - Nguyễn Đổng Chi
        Hồ Tùng Mậu - Nguyễn Cơ Thạch
        Hàm Nghi - Nguyễn Đổng Chi
        Cương Kiên - Đại Linh
        Trần Hữu Dực - Xuân Phương
        Hàm Nghi - Nguyễn Văn Giáp
        Điện Biên Phủ - Cửa Nam
        Lê Đức Thọ - Trần Hữu Dực
        Tứ Hiệp - Ngọc Hồi
        Nguyễn Bặc = Nguyễn Bạc - Nguyễn Bồ
        Cổ Điển - Nguyễn Bặc = Nguyễn Bạc
        Ngô Huy Quỳnh - Bùi Thiện Ngộ
        Thọ Tháp - Khúc Thừa Dụ
        Nguyễn Huy Tưởng - Nguyễn Tuân
        Lê Trọng Tấn - Trần Điền
        Ngụy Như Kon Tum - Nguyễn Tuân
        Vương Thừa Vũ - Nguyễn Ngọc Nại
        Ngụy Như Kon Tum - Lê Văn Thiêm
        Giáp Hải - Lý Thánh Tông
        Trung Kính - Mạc Thái Tổ
        Vũ Phạm Hàm - Nguyễn Chánh
        Văn Khê - Kiến Hưng
        Cao Lỗ - Cổ Loa
        Giải Phóng - Đại Cồ Việt
        Phan Đình Phùng - Hùng Vương
        Âu Cơ - Xuân Diệu
        Trung Hòa - Vũ Phạm Hàm
        Dương Đình Nghệ - Nguyễn Xuân Nham
        Lê Văn Lương - Nguyễn Ngọc Vũ
        Chùa Láng - Huỳnh Thúc Kháng
        Đa Tốn - Giáp Hải
        Mạc Thái Tổ - Nguyễn Xuân Nham
        Kim Mã - Giang Văn Minh
        Lê Văn Lương - Hoàng Ngân
        Chả Cá - Lãn Ông
    """

    private const val HAI_PHONG = """
        Lạch Tray - Nguyễn Bình
        Lạch Tray - Nguyễn Bỉnh Khiêm
        Lạch Tray - An Đà - Đình Đông
        Lạch Tray - Lê Lợi
        Cầu Đất - Lương Khánh Thiện = Lương Khánh Thiện (Phố Ga)
        Cầu Đất - Trần Phú
        Hoàng Văn Thụ - Quang Trung
        Hoàng Văn Thụ - Trần Quang Khải
        Hoàng Văn Thụ - Điện Biên Phủ
        Hoàng Văn Thụ - Nguyễn Tri Phương
        Mê Linh - Nguyễn Đức Cảnh
        Mê Linh - Hai Bà Trưng = Hai Bà Trưng (Cát Dài)
        Mê Linh - Tô Hiệu
        Tô Hiệu - Cát Cụt
        Tô Hiệu - Trần Nguyên Hãn
        Nguyễn Đức Cảnh - Trần Nguyên Hãn
        Nguyễn Văn Linh - Võ Nguyên Giáp
        Võ Nguyên Giáp - Bùi Viện
        Lê Hồng Phong - Nguyễn Bỉnh Khiêm
        Trần Nguyên Hãn - Nguyễn Công Hòa
        Trần Phú - Điện Biên Phủ
        Phạm Văn Đồng = Đường tỉnh 353 = ĐT.353 - Đường tỉnh 363 = ĐT.363
        Tôn Đức Thắng - Hùng Vương
        Lê Thánh Tông - Đà Nẵng
        Đường tỉnh 351 = ĐT.351 - Nguyễn Trường Tộ
        Trường Chinh - Nguyễn Trường Tộ
        Phan Đăng Lưu - Hoàng Quốc Việt
        Lê Lai - Lê Thánh Tông
        Liên Phường - Bùi Viện
    """

    private const val DA_NANG = """
        Nguyễn Văn Linh - Bạch Đằng
        Nguyễn Văn Linh - Trần Phú
        Lê Duẩn - Ông Ích Khiêm
        Hùng Vương - Ông Ích Khiêm
        Hoàng Diệu - Ông Ích Khiêm - Nguyễn Văn Linh
        Tôn Đức Thắng - Trường Chinh - Điện Biên Phủ
        Ngũ Hành Sơn - Hồ Xuân Hương
        Điện Biên Phủ - Hà Huy Tập
        Điện Biên Phủ - Nguyễn Tri Phương
        2 Tháng 9 = 2/9 - Trần Thị Lý = Cầu Trần Thị Lý
        Nguyễn Thị Minh Khai - Quang Trung
        Ông Ích Đường - Cách Mạng Tháng 8 = Cách Mạng Tháng Tám
    """
}
