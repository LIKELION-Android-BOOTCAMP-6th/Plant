package com.a32b.plant.presentation.community.viewmodel

import com.a32b.plant.domain.model.Post
import com.a32b.plant.domain.model.PostAuthor
import com.a32b.plant.domain.model.Tag
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 검색 중에는 페이지 목록의 "더 불러오기"(#835)·"필터 재조회"(#966) 상태를 화면에 반영하지 않는지 확인한다 */
class CommunityListUiStateTest {

    private val loadingMore = CommunityListUiState(posts = listOf(post), hasMore = true, isLoadingMore = true)
    private val filterReloading = loadingMore.copy(posts = emptyList())

    @Test
    fun `검색어가 없고 더 불러오는 중이면 하단 표시를 보여 준다`() {
        assertTrue(loadingMore.showsLoadingIndicator(""))
        // 공백만 있는 검색어는 검색이 아니다 (onSearchQueryChanged와 같은 기준)
        assertTrue(loadingMore.showsLoadingIndicator("  "))
    }

    @Test
    fun `검색 중에는 더 불러오는 중이어도 하단 표시를 보여 주지 않는다`() {
        assertFalse(loadingMore.showsLoadingIndicator("사과"))
    }

    @Test
    fun `더 불러오는 중이 아니거나 글이 없거나 다음 페이지가 없으면 하단 표시를 보여 주지 않는다`() {
        assertFalse(loadingMore.copy(isLoadingMore = false).showsLoadingIndicator(""))
        assertFalse(filterReloading.showsLoadingIndicator(""))
        assertFalse(loadingMore.copy(hasMore = false).showsLoadingIndicator(""))
    }

    @Test
    fun `빈 목록 문구는 검색어가 없을 때만 다음 페이지와 필터 재조회를 기다린다`() {
        assertTrue(loadingMore.isWaitingForPage(""))
        assertFalse(loadingMore.isWaitingForPage("사과"))
        assertTrue(filterReloading.isWaitingForPage(""))
        assertFalse(filterReloading.isWaitingForPage("사과"))
        assertFalse(loadingMore.copy(isLoadingMore = false).isWaitingForPage(""))
    }

    private companion object {
        val post = Post.createOriginal(
            author = PostAuthor(id = "author", nickname = "작성자", profileImg = "1"),
            title = "제목",
            content = "",
            tag = Tag()
        )
    }
}
