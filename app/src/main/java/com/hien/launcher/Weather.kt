package com.hien.launcher

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/** Thời tiết từ Open-Meteo (không cần khóa, không cần vị trí): người dùng tự chọn thành phố. */
object Weather {
    class City(val name: String, val lat: Double, val lon: Double)
    class Hour(val hour: Int, val temp: Int, val code: Int, val rain: Int, val day: Boolean)
    class Day(val code: Int, val max: Int, val min: Int, val rain: Int)
    class Now(val temp: Int, val code: Int, val day: Boolean, val max: Int, val min: Int, val feels: Int? = null, val humidity: Int = 0, val wind: Int = 0,
        val hours: List<Hour> = emptyList(), val days: List<Day> = emptyList())

    val CITIES = listOf(
        City("Hà Nội", 21.03, 105.85), City("TP. Hồ Chí Minh", 10.78, 106.70), City("Đà Nẵng", 16.07, 108.22),
        City("Hải Phòng", 20.86, 106.68), City("Cần Thơ", 10.04, 105.78), City("Huế", 16.46, 107.59),
        City("Bắc Ninh", 21.19, 106.07), City("Biên Hòa", 10.95, 106.82), City("Buôn Ma Thuột", 12.67, 108.04),
        City("Cà Mau", 9.18, 105.15), City("Cao Bằng", 22.67, 106.26), City("Đà Lạt", 11.94, 108.44),
        City("Điện Biên Phủ", 21.39, 103.02), City("Đồng Hới", 17.47, 106.62), City("Hà Giang", 22.82, 104.98),
        City("Hạ Long", 20.95, 107.08), City("Hà Tĩnh", 18.34, 105.90), City("Hưng Yên", 20.65, 106.06),
        City("Lai Châu", 22.40, 103.46), City("Lạng Sơn", 21.85, 106.76), City("Lào Cai", 22.49, 103.97),
        City("Long Xuyên", 10.39, 105.44), City("Mỹ Tho", 10.36, 106.36), City("Nam Định", 20.43, 106.16),
        City("Nha Trang", 12.24, 109.19), City("Ninh Bình", 20.25, 105.97), City("Phan Thiết", 10.93, 108.10),
        City("Phú Quốc", 10.22, 103.96), City("Pleiku", 13.98, 108.00), City("Quảng Ngãi", 15.12, 108.80),
        City("Quy Nhơn", 13.78, 109.22), City("Rạch Giá", 10.01, 105.08), City("Sa Pa", 22.34, 103.84),
        City("Sơn La", 21.33, 103.91), City("Tây Ninh", 11.31, 106.10), City("Thái Nguyên", 21.59, 105.85),
        City("Thanh Hóa", 19.81, 105.78), City("Tuyên Quang", 21.82, 105.21), City("Tuy Hòa", 13.09, 109.32),
        City("Việt Trì", 21.32, 105.40), City("Vinh", 18.67, 105.69), City("Vĩnh Long", 10.25, 105.97),
        City("Vũng Tàu", 10.35, 107.08),
    )

    var now: Now? = null
        private set
    private var forCity = ""
    private var fetchedAt = 0L
    private var triedAt = 0L

    /** Tải lại nếu dữ liệu quá 30 phút; lỗi mạng thì giữ số cũ tối đa 6 giờ. */
    fun refresh(done: () -> Unit) {
        val city = CITIES.find { it.name == Prefs.city }
        val t = System.currentTimeMillis()
        if (city == null) {
            now = null
            forCity = ""
            return
        }
        if (forCity != city.name) {
            forCity = city.name
            now = null
            fetchedAt = 0
            triedAt = 0
            safe("thời tiết đã lưu") {
                val o = JSONObject(Prefs.sp.getString("weather", "{}")!!)
                if (o.optString("city") == city.name) {
                    now = parse(o.getString("body"))
                    if (now!!.days.isNotEmpty()) fetchedAt = o.getLong("at") // bản cũ chưa lưu dự báo thì tải lại ngay
                }
            }
        }
        if (now != null && fetchedAt > 0 && t - fetchedAt > 6 * 3_600_000L) now = null
        if (t - fetchedAt < 30 * 60_000L || t - triedAt < 60_000L) return
        triedAt = t
        Exec.io.execute {
            val body = safe("tải thời tiết") { get(url(city)) } ?: return@execute
            val w = safe("đọc thời tiết") { parse(body) } ?: return@execute
            Exec.main.post {
                if (Prefs.city != city.name) return@post
                now = w
                fetchedAt = System.currentTimeMillis()
                Prefs.set("weather", JSONObject().put("city", city.name).put("at", fetchedAt).put("body", body).toString())
                done()
            }
        }
    }

    fun url(c: City) = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f" +
        "&current=temperature_2m,weather_code,is_day,apparent_temperature,relative_humidity_2m,wind_speed_10m" +
        "&hourly=temperature_2m,weather_code,precipitation_probability,is_day" +
        "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=7", c.lat, c.lon)

    private fun get(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun parse(body: String): Now {
        val o = JSONObject(body)
        val cur = o.getJSONObject("current")
        val d = o.getJSONObject("daily")
        val max = d.getJSONArray("temperature_2m_max")
        val min = d.getJSONArray("temperature_2m_min")
        val sky = d.optJSONArray("weather_code")
        val rain = d.optJSONArray("precipitation_probability_max")
        val days = if (sky == null) emptyList() else (0 until sky.length()).filter { !max.isNull(it) && !min.isNull(it) }
            .map { Day(sky.optInt(it), max.getDouble(it).roundToInt(), min.getDouble(it).roundToInt(), rain?.optInt(it) ?: 0) }
        val hours = o.optJSONObject("hourly")?.let { h ->
            val time = h.getJSONArray("time")
            val temp = h.getJSONArray("temperature_2m")
            // Bắt đầu từ giờ hiện tại; chuỗi giờ dạng ISO nên so như chữ là đúng thứ tự
            val from = cur.optString("time").take(13)
            (0 until time.length()).filter { time.getString(it).take(13) >= from && !temp.isNull(it) }.take(24).map {
                Hour(time.getString(it).substring(11, 13).toInt(), temp.getDouble(it).roundToInt(), h.getJSONArray("weather_code").optInt(it),
                    h.optJSONArray("precipitation_probability")?.optInt(it) ?: 0, h.optJSONArray("is_day")?.optInt(it, 1) != 0)
            }
        }.orEmpty()
        return Now(cur.getDouble("temperature_2m").roundToInt(), cur.getInt("weather_code"), cur.optInt("is_day", 1) == 1, max.getDouble(0).roundToInt(), min.getDouble(0).roundToInt(),
            cur.optDouble("apparent_temperature").takeIf { !it.isNaN() }?.roundToInt(), cur.optInt("relative_humidity_2m"), cur.optDouble("wind_speed_10m", 0.0).roundToInt(), hours, days)
    }

    private fun wet(code: Int) = code in 51..67 || code in 80..82 || code >= 95

    /** Một câu đáng biết trước khi ra khỏi nhà, nếu có. */
    fun advice(w: Now): String? {
        val soon = w.hours.take(12)
        val rain = soon.indexOfFirst { it.rain >= 50 && wet(it.code) }
        return when {
            rain == 0 || wet(w.code) -> soon.firstOrNull { it.rain < 40 && !wet(it.code) }?.let { "Mưa có thể tạnh khoảng ${it.hour} giờ, nhớ mang ô." } ?: "Mưa còn kéo dài, nhớ mang ô."
            rain > 0 -> "Mưa từ khoảng ${soon[rain].hour} giờ, nhớ mang ô."
            w.max >= 36 -> "Nắng gắt, tránh ra ngoài lâu lúc trưa."
            w.min <= 13 -> "Trời rét, mặc ấm khi ra ngoài."
            else -> null
        }
    }

    /** Mã thời tiết WMO sang tiếng Việt. */
    fun describe(code: Int) = when (code) {
        0 -> "Trời quang"
        1 -> "Ít mây"
        2 -> "Có mây"
        3 -> "Nhiều mây"
        45, 48 -> "Sương mù"
        in 51..57 -> "Mưa phùn"
        61, 80 -> "Mưa nhỏ"
        63, 66, 81 -> "Mưa vừa"
        65, 67, 82 -> "Mưa to"
        in 71..77, 85, 86 -> "Có tuyết"
        in 95..99 -> "Có dông"
        else -> "Thời tiết"
    }

    fun icon(w: Now) = icon(w.code, w.day)

    fun icon(code: Int, day: Boolean) = when (code) {
        0, 1 -> if (day) R.drawable.ic_sunny else R.drawable.ic_night
        2 -> if (day) R.drawable.ic_partly else R.drawable.ic_cloudy
        3 -> R.drawable.ic_cloudy
        45, 48 -> R.drawable.ic_fog
        in 71..77, 85, 86 -> R.drawable.ic_snow
        in 95..99 -> R.drawable.ic_storm
        else -> R.drawable.ic_rain
    }
}
