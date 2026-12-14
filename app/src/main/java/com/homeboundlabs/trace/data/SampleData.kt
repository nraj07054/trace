package com.homeboundlabs.trace.data

import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * Test builds only: fills an empty app with about seven months of made-up spends, for screenshots and
 * mockups. Started with
 * adb shell am start -n <pkg>/com.homeboundlabs.trace.MainActivity --ez sample_data true
 * It does nothing if any expense already exists, so it can never mix with someone's real data.
 */
object SampleData {
    private val spends = listOf(
        Triple("Vada pav", Category.Food, 40..80),
        Triple("Chai and samosa", Category.Food, 30..70),
        Triple("Lunch at Café Mocha", Category.Food, 280..520),
        Triple("Dinner with friends", Category.Food, 600..1400),
        Triple("Groceries", Category.Food, 400..1200),
        Triple("Auto to office", Category.Travel, 60..140),
        Triple("Metro card top-up", Category.Travel, 200..500),
        Triple("Cab home", Category.Travel, 180..420),
        Triple("New sneakers", Category.Shopping, 1800..3200),
        Triple("Phone case", Category.Shopping, 300..700),
        Triple("Electricity bill", Category.Bills, 900..1800),
        Triple("Mobile recharge", Category.Bills, 239..299),
        Triple("Movie night", Category.Fun, 350..700),
    )

    /** Returns how many spends were added (0 when the app already had expenses). */
    suspend fun fill(repo: Repository): Int {
        if (repo.count() > 0) return 0
        val rnd = Random(7)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now()
        var added = 0
        for (back in 209 downTo 0) {
            val day = today.minusDays(back.toLong())
            repeat(rnd.nextInt(0, 4)) {
                val (note, category, range) = spends[rnd.nextInt(spends.size)]
                val rupees = rnd.nextInt(range.first, range.last + 1)
                // Odd seconds and millis: rows stamped on an exact minute are treated as old samples and removed.
                val at = day.atTime(rnd.nextInt(8, 22), rnd.nextInt(0, 60), rnd.nextInt(1, 60))
                    .atZone(zone).toInstant().toEpochMilli() + rnd.nextInt(1, 999)
                repo.add(rupees * 100L, category, note, at)
                added++
            }
        }
        return added
    }
}
