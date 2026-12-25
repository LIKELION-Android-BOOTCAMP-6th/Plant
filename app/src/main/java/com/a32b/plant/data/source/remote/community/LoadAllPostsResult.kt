package com.a32b.plant.data.source.remote.community

import com.a32b.plant.data.model.PostDto

data class LoadAllPostsResult(val posts: List<PostDto>, val isFromCache: Boolean)
