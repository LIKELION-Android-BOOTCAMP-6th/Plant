package com.a32b.plant.data.mapper

import com.a32b.plant.data.model.StudyLogDto
import com.a32b.plant.data.model.StudyRewardDto
import com.a32b.plant.domain.model.StudyLog
import com.a32b.plant.domain.model.StudyReward
import com.a32b.plant.domain.model.StudyRewardStatus
import com.a32b.plant.domain.type.ItemType
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

/** 학습 기록과 보상 지급 상태 변환 (#619) */
class StudyLogMapperTest {

    private val startedAt = 1_766_000_000_123L
    private val endedAt = startedAt + 3_600_000L

    private val log = StudyLog(
        title = "제목",
        contents = listOf("a", "b"),
        completedContents = listOf(true, false),
        studyingTime = 3_600_000L,
        createAt = endedAt,
        startedAt = startedAt,
        id = "log-1",
        isSelected = false
    )

    private val dto = StudyLogDto(
        title = "제목",
        contents = listOf("a", "b"),
        completedContents = listOf(true, false),
        studyingTime = 3_600_000L,
        createAt = Timestamp(Date(endedAt)),
        startedAt = Timestamp(Date(startedAt)),
        id = "log-1"
    )

    @Test
    fun `저장된 기록을 밀리초까지 그대로 읽는다`() {
        assertEquals(log, dto.toDomain())
    }

    @Test
    fun `앱 모델을 저장용으로 바꿔도 값이 그대로다`() {
        assertEquals(dto, log.toDto())
    }

    @Test
    fun `저장 시각이 없는 기록을 저장용으로 바꾸면 현재 시각을 쓴다`() {
        val before = System.currentTimeMillis()
        val createAt = log.copy(createAt = null).toDto().createAt.toDate().time
        assertTrue(createAt in before..System.currentTimeMillis())
    }

    @Test
    fun `완료 상태가 목표보다 적으면 미완료로 채우고 많으면 자른다`() {
        fun completed(contents: List<String>, completed: List<Boolean>) =
            dto.copy(contents = contents, completedContents = completed).toDomain().completedContents

        assertEquals(listOf(false, false), completed(listOf("a", "b"), emptyList()))
        assertEquals(listOf(true, false), completed(listOf("a", "b"), listOf(true)))
        assertEquals(listOf(true), completed(listOf("a"), listOf(true, true)))
        assertEquals(emptyList<Boolean>(), completed(emptyList(), listOf(true)))
    }

    // 값을 넣지 않은 DTO로 문서에 필드가 없는 경우를 대신한다. 시각의 기본값은 DTO를 만든 시점의 현재 시각이다
    @Test
    fun `필드가 없는 기록은 기본값으로 읽는다`() {
        val before = System.currentTimeMillis()
        val result = StudyLogDto().toDomain()
        val now = before..System.currentTimeMillis()

        assertEquals("", result.title)
        assertEquals(emptyList<String>(), result.contents)
        assertEquals(emptyList<Boolean>(), result.completedContents)
        assertEquals(0L, result.studyingTime)
        assertTrue(result.createAt!! in now)
        assertTrue(result.startedAt in now)
        assertEquals(StudyRewardStatus.None, StudyLogDto().toRewardStatus())
    }

    @Test
    fun `지급 대기와 지급됨 상태를 구분하고 확인 여부를 함께 읽는다`() {
        val rewardDto = StudyRewardDto(items = listOf("heart"), box = 1L)
        val reward = StudyReward(items = listOf(ItemType.HEART), boxCount = 1)

        assertEquals(StudyRewardStatus.Pending, dto.copy(rewardStatus = "pending").toRewardStatus())
        for (isSeen in listOf(true, false)) {
            assertEquals(
                StudyRewardStatus.Granted(reward, isSeen),
                dto.copy(rewardStatus = "granted", reward = rewardDto, rewardSeen = isSeen).toRewardStatus()
            )
        }
    }

    @Test
    fun `보상이 없거나 모르는 상태이거나 지급됨인데 내용이 없으면 보상 없음으로 읽는다`() {
        for (status in listOf("none", "", "unknown", "granted")) {
            assertEquals(status, StudyRewardStatus.None, dto.copy(rewardStatus = status, reward = null).toRewardStatus())
        }
    }

    @Test
    fun `보상 아이템은 순서와 중복을 유지하고 모르는 키와 box 키는 건너뛴다`() {
        val result = StudyRewardDto(
            items = listOf("water", "heart", "cactus", "heart", "box", "sun", "fertilizer", "nutrient"),
            box = 2L
        ).toDomain()

        assertEquals(
            listOf(
                ItemType.WATER, ItemType.HEART, ItemType.HEART,
                ItemType.SUN, ItemType.FERTILIZER, ItemType.NUTRIENT
            ),
            result.items
        )
        assertEquals(2, result.boxCount)
        assertEquals(StudyReward(emptyList(), 0), StudyRewardDto().toDomain())
    }
}
