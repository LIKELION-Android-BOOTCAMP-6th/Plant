package com.a32b.plant.domain.model

/** 검색용 전체 글 (#837). [isFromCache]가 true면 서버에서 확인하지 못해 기기에 저장된 글만 들어 있을 수 있다 */
data class AllPosts(val posts: List<Post>, val isFromCache: Boolean)
