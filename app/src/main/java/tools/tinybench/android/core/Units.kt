package tools.tinybench.android.core

import androidx.annotation.StringRes
import tools.tinybench.android.R

/** A unit, by how much of the first unit of its kind it is. Temperatures also have another zero. */
class MeasureUnit(val id: String, @param:StringRes val title: Int, val factor: Double, private val zero: Double = 0.0) {
    fun toBase(value: Double) = (value + zero) * factor
    fun fromBase(value: Double) = value / factor - zero
}

/** What can be measured, with the two units to start with. */
enum class Measure(@param:StringRes val title: Int, private val from: String, private val to: String, val units: List<MeasureUnit>) {
    LENGTH(R.string.measure_length, "km", "mi", listOf(
        MeasureUnit("mm", R.string.unit_length_mm, 0.001),
        MeasureUnit("cm", R.string.unit_length_cm, 0.01),
        MeasureUnit("m", R.string.unit_length_m, 1.0),
        MeasureUnit("km", R.string.unit_length_km, 1000.0),
        MeasureUnit("in", R.string.unit_length_in, 0.0254),
        MeasureUnit("ft", R.string.unit_length_ft, 0.3048),
        MeasureUnit("yd", R.string.unit_length_yd, 0.9144),
        MeasureUnit("mi", R.string.unit_length_mi, 1609.344),
        MeasureUnit("nmi", R.string.unit_length_nmi, 1852.0),
    )),
    WEIGHT(R.string.measure_weight, "kg", "lb", listOf(
        MeasureUnit("mg", R.string.unit_weight_mg, 1e-6),
        MeasureUnit("g", R.string.unit_weight_g, 0.001),
        MeasureUnit("kg", R.string.unit_weight_kg, 1.0),
        MeasureUnit("t", R.string.unit_weight_t, 1000.0),
        MeasureUnit("oz", R.string.unit_weight_oz, 0.028349523125),
        MeasureUnit("lb", R.string.unit_weight_lb, 0.45359237),
        MeasureUnit("st", R.string.unit_weight_st, 6.35029318),
        MeasureUnit("ton", R.string.unit_weight_ton, 907.18474),
    )),
    TEMP(R.string.measure_temp, "c", "f", listOf(
        MeasureUnit("c", R.string.unit_temp_c, 1.0),
        MeasureUnit("f", R.string.unit_temp_f, 5.0 / 9, -32.0),
        MeasureUnit("k", R.string.unit_temp_k, 1.0, -273.15),
    )),
    AREA(R.string.measure_area, "m2", "ft2", listOf(
        MeasureUnit("cm2", R.string.unit_area_cm2, 1e-4),
        MeasureUnit("m2", R.string.unit_area_m2, 1.0),
        MeasureUnit("ha", R.string.unit_area_ha, 1e4),
        MeasureUnit("km2", R.string.unit_area_km2, 1e6),
        MeasureUnit("in2", R.string.unit_area_in2, 0.00064516),
        MeasureUnit("ft2", R.string.unit_area_ft2, 0.09290304),
        MeasureUnit("yd2", R.string.unit_area_yd2, 0.83612736),
        MeasureUnit("ac", R.string.unit_area_ac, 4046.8564224),
        MeasureUnit("mi2", R.string.unit_area_mi2, 2589988.110336),
    )),
    VOLUME(R.string.measure_volume, "l", "gal", listOf(
        MeasureUnit("ml", R.string.unit_volume_ml, 0.001),
        MeasureUnit("l", R.string.unit_volume_l, 1.0),
        MeasureUnit("m3", R.string.unit_volume_m3, 1000.0),
        MeasureUnit("tsp", R.string.unit_volume_tsp, 0.00492892159375),
        MeasureUnit("tbsp", R.string.unit_volume_tbsp, 0.0147867647812),
        MeasureUnit("floz", R.string.unit_volume_floz, 0.0295735295625),
        MeasureUnit("cup", R.string.unit_volume_cup, 0.2365882365),
        MeasureUnit("pt", R.string.unit_volume_pt, 0.473176473),
        MeasureUnit("qt", R.string.unit_volume_qt, 0.946352946),
        MeasureUnit("gal", R.string.unit_volume_gal, 3.785411784),
        MeasureUnit("galuk", R.string.unit_volume_galuk, 4.54609),
    )),
    SPEED(R.string.measure_speed, "kmh", "mph", listOf(
        MeasureUnit("ms", R.string.unit_speed_ms, 1.0),
        MeasureUnit("kmh", R.string.unit_speed_kmh, 1 / 3.6),
        MeasureUnit("mph", R.string.unit_speed_mph, 0.44704),
        MeasureUnit("kn", R.string.unit_speed_kn, 1852.0 / 3600),
        MeasureUnit("fts", R.string.unit_speed_fts, 0.3048),
    )),
    TIME(R.string.measure_time, "h", "min", listOf(
        MeasureUnit("ms", R.string.unit_time_ms, 0.001),
        MeasureUnit("s", R.string.unit_time_s, 1.0),
        MeasureUnit("min", R.string.unit_time_min, 60.0),
        MeasureUnit("h", R.string.unit_time_h, 3600.0),
        MeasureUnit("d", R.string.unit_time_d, 86400.0),
        MeasureUnit("wk", R.string.unit_time_wk, 604800.0),
        MeasureUnit("yr", R.string.unit_time_yr, 31557600.0),
    )),
    DATA(R.string.measure_data, "GB", "MiB", listOf(
        MeasureUnit("b", R.string.unit_data_b, 0.125),
        MeasureUnit("B", R.string.unit_data_byte, 1.0),
        MeasureUnit("KB", R.string.unit_data_kb, 1e3),
        MeasureUnit("MB", R.string.unit_data_mb, 1e6),
        MeasureUnit("GB", R.string.unit_data_gb, 1e9),
        MeasureUnit("TB", R.string.unit_data_tb, 1e12),
        MeasureUnit("KiB", R.string.unit_data_kib, 1024.0),
        MeasureUnit("MiB", R.string.unit_data_mib, 1024.0 * 1024),
        MeasureUnit("GiB", R.string.unit_data_gib, 1024.0 * 1024 * 1024),
        MeasureUnit("TiB", R.string.unit_data_tib, 1024.0 * 1024 * 1024 * 1024),
    )),
    PRESSURE(R.string.measure_pressure, "bar", "psi", listOf(
        MeasureUnit("pa", R.string.unit_pressure_pa, 1.0),
        MeasureUnit("kpa", R.string.unit_pressure_kpa, 1000.0),
        MeasureUnit("bar", R.string.unit_pressure_bar, 1e5),
        MeasureUnit("atm", R.string.unit_pressure_atm, 101325.0),
        MeasureUnit("psi", R.string.unit_pressure_psi, 6894.757293168),
        MeasureUnit("mmhg", R.string.unit_pressure_mmhg, 133.322387415),
    )),
    ENERGY(R.string.measure_energy, "kcal", "kj", listOf(
        MeasureUnit("j", R.string.unit_energy_j, 1.0),
        MeasureUnit("kj", R.string.unit_energy_kj, 1000.0),
        MeasureUnit("cal", R.string.unit_energy_cal, 4.184),
        MeasureUnit("kcal", R.string.unit_energy_kcal, 4184.0),
        MeasureUnit("wh", R.string.unit_energy_wh, 3600.0),
        MeasureUnit("kwh", R.string.unit_energy_kwh, 3.6e6),
        MeasureUnit("btu", R.string.unit_energy_btu, 1055.05585262),
    )),
    ;

    fun unit(id: String): MeasureUnit = units.first { it.id == id }
    val first: MeasureUnit get() = unit(from)
    val second: MeasureUnit get() = unit(to)
}
