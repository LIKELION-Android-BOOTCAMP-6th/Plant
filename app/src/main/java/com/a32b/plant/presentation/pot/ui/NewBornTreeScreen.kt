package com.a32b.plant.presentation.pot.ui

import com.a32b.plant.presentation.core.extension.potResId
import com.a32b.plant.domain.type.PotType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessStarted
import androidx.navigation.NavController
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.presentation.pot.viewmodel.NewBornTreeViewModel
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.a32b.plant.presentation.core.component.BackTopBar
import com.a32b.plant.presentation.core.component.LoadableScreen
import com.a32b.plant.presentation.core.component.TagSheet
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.util.PotNameRule
import com.a32b.plant.presentation.core.extension.showToast

@Composable
fun NewBornTreeScreen(navController: NavController,
                      viewModel: NewBornTreeViewModel = hiltViewModel()
){
    val context = LocalContext.current
    val tags by viewModel.dbTags.collectAsState()
    val isUploading by viewModel.isUploading.collectAsState()
    val selectablePotTypes by viewModel.selectablePotTypes.collectAsState()
    val selectedPotType by viewModel.selectedPotType.collectAsState()

    var selectedTag by remember { mutableStateOf<Tag?>(null) }
    var potName by remember {mutableStateOf("")}
    //실패
    LaunchedEffect(Unit) {
        viewModel.errorMessage.collect { message ->
            if (message.isNotEmpty()) {
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    // 태그 목록 첫 방출 전에는 로딩 표시 — 전환 중 빈 폼 노출 방지 (#384)
    LoadableScreen(viewModel) {
        Scaffold(
            // edge-to-edge라 adjustResize만으로는 창이 줄지 않아 키보드 높이만큼 직접 여백을 준다 (#671).
            // Scaffold 전체에 줘야 하단 완료 버튼도 키보드 위로 올라간다.
            modifier = Modifier.imePadding(),
            topBar = {
                // 저장 중에는 상단바 뒤로가기만 막는다 (시스템 뒤로가기는 이전처럼 막지 않음)
                BackTopBar(
                    title = "새 화분 만들기",
                    // 연타해도 아래 화면까지 닫히지 않도록 이 화면만 대상으로 pop
                    onBack = { navController.popBackStack<Routes.NewBornTree>(inclusive = true) },
                    backEnabled = !isUploading
                )
              },
            bottomBar = {
                // 하단 버튼
                Button(
                    // 저장이 끝나 화면이 닫히는 전환 중에 다시 눌러도 무시한다 (#672). 저장 중 연타는 ViewModel이 막는다
                    onClick = dropUnlessStarted {
                        selectedTag?.let { tag ->
                            viewModel.createPot(tag, potName) { notice ->
                                // 오프라인이면 "연결되면 자동으로 처리돼요" 안내 후 닫기 (#640)
                                notice?.let { context.showToast(it) }
                                // 결과를 기다리는 중 뒤로가기로 이미 닫혔으면 아래 화면까지 닫지 않도록 이 화면만 대상으로 pop (#385와 같은 방식)
                                navController.popBackStack<Routes.NewBornTree>(inclusive = true)
                            }
                        }
                    },
                    enabled = checkEnable(selectedTag,potName,isUploading),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                        .height(60.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        disabledContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if(isUploading){
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary)
                    }else{
                        Text("완료", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
          ) { paddingValues ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .background(MaterialTheme.colorScheme.background),
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {


                // 화분 기본 이미지
                item {
                    Spacer(modifier = Modifier.height(15.dp))
                    Box(
                        modifier = Modifier
                            .size(220.dp)
                            // 내 화분 목록 카드(PotListScreen)와 같은 배경·모서리
                            .clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ){
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            // 고른 종류의 lv0 그림 (#889)
                            Image(
                                painter = painterResource(selectedPotType.potResId(0)),
                                contentDescription = null,
                                modifier = Modifier.size(170.dp)
                            )
                        }
                    }
                }
                // 화분 종류 선택 (#889): 산 종류가 있을 때만 보인다 (기본 화분만 있으면 예전 화면 그대로)
                if (selectablePotTypes.size > 1) {
                    item {
                        PotTypeSelector(
                            types = selectablePotTypes,
                            selected = selectedPotType,
                            enabled = !isUploading,
                            onSelect = viewModel::selectPotType
                        )
                    }
                }
                // 태그 출력
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp)
                    ) {
                        Text(
                            "태그 선택", style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )

                        //태그
                        TagSheet(
                            tags = tags,
                            init = if (selectedTag != null) listOf(selectedTag!!) else emptyList(),
                            isMultiSelected = false,
                            enable = !isUploading,
                            onSelectedChange = { selectedList ->
                                if (selectedList.isNotEmpty()) {
                                    selectedTag = selectedList[0]
                                }
                            }
                        )

                        selectedTag?.let {
                            Text(
                                text = "선택됨: ${it.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, start = 4.dp)
                            )
                        }
                    }

                }
                // 제목 입력
                item {
                    val maxLength = PotNameRule.MAX_LENGTH

                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("화분 이름",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(bottom = 11.dp)
                        )
                        OutlinedTextField(
                            value = potName,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            onValueChange = { input ->
                                // 1. 줄바꿈 입력 방지
                                if (!input.contains("\n")) {
                                    // 2. 글자 수 제한 및 토스트 알림 로직
                                    if (input.length <= maxLength) {
                                        potName = input
                                    } else {
                                        // 15글자를 초과해서 입력하려고 하면 토스트 발생
                                        context.showToast("${maxLength}글자 이하로 입력해주세요.")
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(
                                text="이름을 입력하세요 (최대 ${maxLength}글자)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondary
                            )},

                            // 한 줄 입력 고정
                            singleLine = true,

                            // 3. 텍스트필드 우측 하단에 실시간 글자수 표시
                            supportingText = {
                                Text(
                                    text = "${potName.length} / $maxLength",
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.End, // 우측 정렬
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (potName.length >= maxLength) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline // 15글자 도달 시 붉은색
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}
fun checkEnable(selectedTag:Tag?, potName:String, isUploading: Boolean): Boolean{
    if(selectedTag != null && potName.trim().isNotEmpty() && !isUploading){
        return true
    }
    return false

}

/** 새 화분 종류 고르기 (#889). 종류마다 lv0 그림과 이름을 가로로 늘어놓는다 */
@Composable
private fun PotTypeSelector(
    types: List<PotType>,
    selected: PotType,
    enabled: Boolean,
    onSelect: (PotType) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
        Text(
            "화분 종류", style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(vertical = 8.dp)
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            types.forEach { type ->
                val isSelected = type == selected
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(80.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            width = if (isSelected) 3.dp else 0.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            shape = MaterialTheme.shapes.medium
                        )
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onSelect(type) }
                        )
                        .padding(vertical = 8.dp)
                ) {
                    Image(
                        painter = painterResource(type.potResId(0)),
                        contentDescription = null,
                        modifier = Modifier.size(64.dp)
                    )
                    Text(
                        text = type.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
