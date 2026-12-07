package com.drivertruth.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LightsAndParserTest {

    // ---------- traffic lights: net 50-80 is "normal" (black), above is green, below is red ----------

    @Test fun netBands() {
        assertEquals(Light.GREEN, Lights.net(80.01))
        assertEquals(Light.NORMAL, Lights.net(80.0))
        assertEquals(Light.NORMAL, Lights.net(65.0))
        assertEquals(Light.NORMAL, Lights.net(50.0))
        assertEquals(Light.RED, Lights.net(49.99))
        assertEquals(Light.RED, Lights.net(-10.0))
    }

    @Test fun timeBands() {
        assertEquals(Light.GREEN, Lights.time(10.0))
        assertEquals(Light.GREEN, Lights.time(25.0))
        assertEquals(Light.NORMAL, Lights.time(25.1))
        assertEquals(Light.NORMAL, Lights.time(40.0))
        assertEquals(Light.RED, Lights.time(40.1))
    }

    @Test fun verdictRules() {
        assertEquals(Light.GREEN, Lights.verdict(Light.GREEN, Light.GREEN))
        assertEquals(Light.NORMAL, Lights.verdict(Light.GREEN, Light.NORMAL))
        assertEquals(Light.NORMAL, Lights.verdict(Light.NORMAL, Light.NORMAL))
        assertEquals(Light.RED, Lights.verdict(Light.GREEN, Light.RED))
        assertEquals(Light.RED, Lights.verdict(Light.RED, Light.NORMAL))
    }

    @Test fun evaluateCombines() {
        val l = Lights.evaluate(net = 95.0, minutes = 20.0)
        assertEquals(Light.GREEN, l.netLight)
        assertEquals(Light.GREEN, l.timeLight)
        assertEquals(Light.GREEN, l.verdict)
        assertEquals(Light.RED, Lights.evaluate(30.0, 20.0).verdict)
    }

    @Test fun customRulesAreRespected() {
        val r = LightRules(netGood = 120.0, netBad = 70.0, timeGood = 15.0, timeBad = 30.0)
        assertEquals(Light.NORMAL, Lights.net(100.0, r))
        assertEquals(Light.NORMAL, Lights.time(20.0, r))
        assertFailsWith<IllegalArgumentException> { LightRules(netGood = 40.0, netBad = 50.0) }
    }

    // ---------- offer parser ----------

    @Test fun parsesLabelledOffer() {
        val p = OfferParser.parse(listOf("Accept", "₹ 120", "Pickup", "1.2 km away", "Drop", "6.5 km", "8 min", "22 min"))
        assertNotNull(p)
        assertEquals(120.0, p.fare)
        assertEquals(1.2, p.pickupKm)
        assertEquals(6.5, p.tripKm)
        assertEquals(8.0, p.pickupMin)
        assertEquals(22.0, p.tripMin)
    }

    @Test fun parsesInlineText() {
        val p = OfferParser.parse(listOf("₹95", "2.1 km away • 5 mins", "Drop 9.4 km • 31 mins"))
        assertNotNull(p)
        assertEquals(95.0, p.fare)
        assertEquals(2.1, p.pickupKm)
        assertEquals(9.4, p.tripKm)
        assertEquals(31.0, p.tripMin)
    }

    @Test fun metresAreConvertedForPickup() {
        val p = OfferParser.parse(listOf("₹ 60", "800 m away", "4.0 km"))
        assertNotNull(p)
        assertEquals(0.8, p.pickupKm)
        assertEquals(4.0, p.tripKm)
    }

    @Test fun minutesAreNotMistakenForMetres() {
        val p = OfferParser.parse(listOf("₹ 60", "1.0 km", "3.0 km", "12 min"))
        assertNotNull(p)
        assertEquals(1.0, p.pickupKm)
        assertEquals(12.0, p.tripMin) // only one minutes value: treated as trip time
        assertNull(p.pickupMin)
    }

    @Test fun picksLargestRupeeAndIgnoresCommas() {
        val p = OfferParser.parse(listOf("Bonus ₹10", "₹ 1,250", "1 km", "2 km"))
        assertNotNull(p)
        assertEquals(1250.0, p.fare)
    }

    // ---------- target-based colours ----------

    // Target 1000 net in 3 hours: 333 per shift hour, about 556 per riding hour (40% idle).
    private val hard = TargetState(target = 1000.0, earned = 0.0, hoursWorked = 0.0, hoursRemaining = 3.0)
    // Target 600 in 8 hours: 75 per shift hour, 125 per riding hour.
    private val easy = TargetState(target = 600.0, earned = 0.0, hoursWorked = 0.0, hoursRemaining = 8.0)

    @Test fun neededRatePerRideHour() {
        assertEquals(555.56, TargetLights.neededPerRideHour(hard), 0.01)
        assertEquals(125.0, TargetLights.neededPerRideHour(easy), 0.001)
    }

    @Test fun hardTargetMakesOrdinaryOrdersRed() {
        assertEquals(Light.RED, TargetLights.light(rideNet = 80.0, rideMinutes = 28.0, state = hard)) // about 171/h vs 556 needed
        assertEquals(Light.NORMAL, TargetLights.light(rideNet = 300.0, rideMinutes = 30.0, state = hard)) // 600/h
        assertEquals(Light.GREEN, TargetLights.light(rideNet = 400.0, rideMinutes = 30.0, state = hard)) // 800/h
    }

    @Test fun easyTargetMakesTheSameOrderGreen() {
        assertEquals(Light.GREEN, TargetLights.light(rideNet = 80.0, rideMinutes = 28.0, state = easy)) // 171/h vs 125 needed
        assertEquals(Light.NORMAL, TargetLights.light(rideNet = 60.0, rideMinutes = 28.0, state = easy)) // 129/h
        assertEquals(Light.RED, TargetLights.light(rideNet = 40.0, rideMinutes = 28.0, state = easy)) // 86/h
    }

    @Test fun lossIsAlwaysRedAndNoTimeLeftIsRed() {
        assertEquals(Light.RED, TargetLights.light(-5.0, 20.0, easy))
        val none = TargetState(target = 1000.0, earned = 200.0, hoursWorked = 3.0, hoursRemaining = 0.0)
        assertEquals(Light.RED, TargetLights.light(100.0, 20.0, none))
    }

    @Test fun needGetsEasierAsMoneyComesIn() {
        val later = hard.copy(earned = 500.0, hoursWorked = 1.5, hoursRemaining = 1.5)
        // 500 left in 1.5 h is the same 333/h; with 700 earned it drops.
        assertEquals(TargetLights.neededPerRideHour(hard), TargetLights.neededPerRideHour(later), 0.01)
        val ahead = hard.copy(earned = 700.0, hoursWorked = 1.5, hoursRemaining = 1.5)
        assertEquals(true, TargetLights.neededPerRideHour(ahead) < TargetLights.neededPerRideHour(hard))
    }

    @Test fun difficultyComparesNeedWithUsualRate() {
        // Usual 100 per riding hour is 60 per shift hour. Needing 333 is about 5.6x harder.
        assertEquals(5.56, TargetLights.difficulty(hard, usualPerRideHour = 100.0), 0.01)
        assertEquals(1.25, TargetLights.difficulty(easy, usualPerRideHour = 100.0), 0.01)
    }

    // ---------- fare shown as a sum: 39+19 ----------

    private fun fareOf(vararg texts: String) = OfferParser.parse(texts.toList() + listOf("1 km", "2 km"))?.fare

    @Test fun sumsFareAndAddOnInOneText() {
        assertEquals(58.0, fareOf("₹39+19"))
        assertEquals(58.0, fareOf("₹ 39 + ₹ 19"))
        assertEquals(58.0, fareOf("39+19"))          // the whole text is the sum
        assertEquals(97.0, fareOf("₹ 60 + 25 + 12"))
    }

    @Test fun sumsAddOnShownAsNextText() {
        assertEquals(58.0, fareOf("₹39", "+₹19"))
        assertEquals(58.0, fareOf("₹ 39", "+ 19"))
    }

    @Test fun plusSignsInOtherTextAreNotFares() {
        assertEquals(40.0, fareOf("₹40", "3+1 seats"))   // 4 is smaller than 40 anyway
        assertEquals(null, fareOf("3+1 seats"))          // no rupee sign and not a pure sum
    }

    // ---------- several offers on one screen ----------

    private fun card(fare: String, pick: String, drop: String) =
        TextNode(listOf(fare), listOf(TextNode(listOf("Pickup", pick)), TextNode(listOf("Drop", drop))))

    @Test fun threeCardsComeOutSeparatelyInOrder() {
        val screen = TextNode(
            listOf("Orders"),
            listOf(
                TextNode(listOf("Online"), listOf(
                    card("₹ 120", "1.2 km", "6.5 km"),
                    card("₹ 80", "0.8 km", "3.0 km"),
                    card("₹ 210", "2.0 km", "11.0 km"),
                )),
            ),
        )
        val all = OfferParser.parseAll(screen)
        assertEquals(listOf(120.0, 80.0, 210.0), all.map { it.fare })
        assertEquals(listOf(1.2, 0.8, 2.0), all.map { it.pickupKm })
        assertEquals(listOf(6.5, 3.0, 11.0), all.map { it.tripKm })
    }

    @Test fun singleCardIsOneOfferAndIgnoresEarningsBanner() {
        val screen = TextNode(listOf("Today ₹ 640"), listOf(card("₹ 95", "1.0 km", "5.0 km")))
        val all = OfferParser.parseAll(screen)
        assertEquals(1, all.size)
        assertEquals(95.0, all[0].fare)
    }

    @Test fun moreThanThreeAreCappedAndDuplicatesRemoved() {
        val four = TextNode(emptyList(), List(4) { card("₹ ${100 + it}", "1 km", "${it + 2} km") })
        assertEquals(3, OfferParser.parseAll(four).size)
        val twins = TextNode(emptyList(), listOf(card("₹ 70", "1 km", "4 km"), card("₹ 70", "1 km", "4 km")))
        assertEquals(1, OfferParser.parseAll(twins).size)
    }

    @Test fun flatScreenStillParsesAsOneOffer() {
        val flat = TextNode(listOf("₹ 120", "1.2 km away", "6.5 km"))
        assertEquals(1, OfferParser.parseAll(flat).size)
    }

    @Test fun returnsNullWhenNotSure() {
        assertNull(OfferParser.parse(listOf("Home", "Earnings", "₹ 450")))            // no distances
        assertNull(OfferParser.parse(listOf("1.2 km", "6.5 km")))                      // no fare
        assertNull(OfferParser.parse(listOf("₹ 80", "3.0 km")))                        // only one distance
        assertNull(OfferParser.parse(emptyList()))
    }
}
