package com.a32b.plant.presentation.core.component

import com.a32b.plant.domain.type.PotType
import org.junit.Assert.assertEquals
import org.junit.Test

/** 한정판 판매 마지막 날 문구 (#890) */
class LimitedEditionTest {

    @Test
    fun `sale end label uses KST date`() {
        // 크리스마스 트리 판매 마지막 시각은 KST 2027-01-04 23:59:59.999 (UTC로는 01-04 14:59)
        assertEquals("2027.01.04 까지", LimitedEditionText.saleEnd(requireNotNull(PotType.XMAS1.saleEndsAtMillis)))
        // UTC 2026-12-31T15:00Z = KST 2027-01-01 00:00
        assertEquals("2027.01.01 까지", LimitedEditionText.saleEnd(1_798_729_200_000L))
    }
}
