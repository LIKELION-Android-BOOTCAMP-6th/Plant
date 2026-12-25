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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessStarted
import androidx.navigation.NavController
import com.a32b.plant.R
import com.a32b.plant.core.navigation.Routes
import com.a32b.plant.presentation.pot.viewmodel.NewBornTreeEvent
import com.a32b.plant.presentation.pot.viewmodel.NewBornTreeViewModel
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.a32b.plant.presentation.core.component.BackTopBar
import com.a32b.plant.presentation.core.component.FitOneLineText
import com.a32b.plant.presentation.core.component.LoadableScreen
import com.a32b.plant.presentation.core.component.TagSheet
import com.a32b.plant.presentation.core.component.announceLoading
import com.a32b.plant.domain.model.Tag
import com.a32b.plant.domain.util.PotNameRule
import com.a32b.plant.presentation.core.extension.showToast
import com.a32b.plant.presentation.theme.subtleTextColor
import com.a32b.plant.presentation.theme.textColorOnPrimary

@Composable
fun NewBornTreeScreen(navController: NavController,
                      viewModel: NewBornTreeViewModel = hiltViewModel()
){
    val context = LocalContext.current
    val tags = viewModel.tags
    val isUploading by viewModel.isUploading.collectAsState()
    val selectablePotTypes by viewModel.selectablePotTypes.collectAsState()
    val selectedPotType by viewModel.selectedPotType.collectAsState()

    // 큰 화면 회전 등으로 Activity가 다시 만들어져도 고른 태그와 입력한 이름을 유지한다 (#613). Tag는 저장할 수 없어 id만 저장한다
    var selectedTagId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedTag = tags.find { it.id == selectedTagId }
    var potName by rememberSaveable { mutableStateOf("") }
    // 완료·실패
    LaunchedEffect(Unit) {
        viewModel.event.collect { event ->
            when (event) {
                is NewBornTreeEvent.ShowToast -> context.showToast(event.message, Toast.LENGTH_LONG)
                is NewBornTreeEvent.Created -> {
                    context.showToast(event.notice)
                    // 결과를 기다리는 중 뒤로가기로 이미 닫혔으면 아래 화면까지 닫지 않도록 이 화면만 대상으로 pop (#385와 같은 방식)
                    navController.popBackStack<Routes.NewBornTree>(inclusive = true)
                }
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
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp)
                        .height(60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Button(
                        // 저장이 끝나 화면이 닫히는 전환 중에 다시 눌러도 무시한다 (#672). 저장 중 연타는 ViewModel이 막는다
                        onClick = dropUnlessStarted {
                            selectedTag?.let { tag -> viewModel.createPot(tag, potName) }
                        },
                        enabled = checkEnable(selectedTag,potName,isUploading),
                        modifier = Modifier.fillMaxSize(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            disabledContentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(
                            "완료",
                            style = MaterialTheme.typography.titleMedium,
                            // 저장 중에도 글자를 지우지 않고 투명하게만 해서 TalkBack에 버튼 이름이 남게 한다 (#1001)
                            color = if (isUploading) Color.Transparent
                                    else textColorOnPrimary(isPrimary = checkEnable(selectedTag, potName, isUploading))
                        )
                    }
                    // 버튼과 진행 안내가 따로 읽히게 버튼 위에 겹쳐 그린다 (#1001)
                    if (isUploading) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(24.dp)
                                .announceLoading(stringResource(R.string.loading_in_progress)),
                            color = MaterialTheme.colorScheme.onPrimary
                        )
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
                            init = listOfNotNull(selectedTag),
                            isMultiSelected = false,
                            enable = !isUploading,
                            onSelectedChange = { selectedList ->
                                if (selectedList.isNotEmpty()) {
                                    selectedTagId = selectedList[0].id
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
                                    color = if (potName.length >= maxLength) MaterialTheme.colorScheme.error else subtleTextColor() // 15글자 도달 시 붉은색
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

// 고른 종류의 테두리 두께. 이름이 테두리와 겹치지 않게 이름 좌우 여백으로도 쓴다 (#987)
private val SELECTED_BORDER_WIDTH = 3.dp
// 글자를 키워 이름이 칸에 안 들어갈 때 줄일 수 있는 가장 작은 크기 ("크리스마스 트리"가 글꼴 2.0에서 들어가는 크기, #987)
private val POT_TYPE_NAME_MIN_FONT_SIZE = 5.5.sp

/**
 * 새 화분 종류 고르기 (#889). 종류마다 lv0 그림과 이름을 가로로 늘어놓는다
 * @param onNameTextLayout 이름을 실제로 그린 배치 결과(줄인 크기 포함). 테스트에서만 넘긴다 (#987)
 */
@Composable
internal fun PotTypeSelector(
    types: List<PotType>,
    selected: PotType,
    enabled: Boolean,
    onSelect: (PotType) -> Unit,
    onNameTextLayout: ((PotType, TextLayoutResult) -> Unit)? = null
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
                            width = if (isSelected) SELECTED_BORDER_WIDTH else 0.dp,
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
                    // 글자를 키워 폭이 모자라면 줄여서 한 줄로 끝까지 보인다. 최소 크기에서도 넘치는 이름만 말줄임한다 (#987)
                    FitOneLineText(
                        text = type.displayName,
                        // 고른 종류는 테두리로만 표시한다. 글자를 primary로 바꾸면 surfaceVariant 배경에서 잘 안 보인다 (라이트 약 1.9:1)
                        style = MaterialTheme.typography.bodySmall,
                        minFontSize = POT_TYPE_NAME_MIN_FONT_SIZE,
                        modifier = Modifier.padding(horizontal = SELECTED_BORDER_WIDTH),
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = onNameTextLayout?.let { callback -> { callback(type, it) } }
                    )
                }
            }
        }
    }
}
