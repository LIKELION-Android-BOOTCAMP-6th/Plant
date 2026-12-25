package com.a32b.plant.data.repository

import com.a32b.plant.data.model.PotDto
import com.a32b.plant.data.source.remote.pot.PotNotFoundException

/*
 * 화분 쓰기가 거부된 뒤, 서버에서 읽은 화분으로 "먼저 도착한 같은 쓰기(연타·재전송)가 이미 반영됐는지" 판단한다 (#455, #872).
 * 삭제가 아닌 작업에서 화분이 없으면 반영 여부가 아니라 없는 화분이므로 [PotNotFoundException]을 던진다.
 */

internal fun isPotDeleteApplied(serverPot: PotDto?): Boolean = serverPot == null

internal fun isPotCompleteApplied(serverPot: PotDto?): Boolean = serverPot.orThrowNotFound().isCompleted

internal fun isPotRestoreApplied(serverPot: PotDto?): Boolean = !serverPot.orThrowNotFound().isCompleted

internal fun isPotLevelUpApplied(serverPot: PotDto?, newLevel: Int): Boolean =
    serverPot.orThrowNotFound().potLevel == newLevel

private fun PotDto?.orThrowNotFound(): PotDto = this ?: throw PotNotFoundException()
