package com.qingji.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.theme.Dimens
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.SurfacePrimary
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.TextSizes
import com.qingji.app.ui.theme.pressable


/** 进度照片：横向缩略图。 */
@Composable
internal fun ProgressPhotoCard(
    photos: List<com.qingji.app.data.local.entity.ProgressPhoto>,
    onAdd: () -> Unit,
    onDelete: (Long) -> Unit,
    onViewAll: () -> Unit = {}
) {
    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = s("进度照片"),
                        fontSize = TextSizes.CardTitle,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    if (photos.isNotEmpty()) {
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "${photos.size} ${s("张")}",
                            fontSize = TextSizes.Caption,
                            color = TextSecondary
                        )
                    }
                }
                if (photos.isEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = s("拍一张留个底，过段时间对比最有感觉"),
                        fontSize = TextSizes.Caption,
                        color = TextSecondary
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (photos.isNotEmpty()) {
                    Text(
                        text = s("查看全部"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier
                            .clip(RoundedCornerShape(Dimens.TinyCorner))
                            .background(SurfacePrimary)
                            .border(1.dp, QingJiGreenDark, RoundedCornerShape(Dimens.TinyCorner))
                            .pressable { onViewAll() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                Text(
                    text = s("+ 添加"),
                    fontSize = 12.sp,
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Dimens.TinyCorner))
                        .background(QingJiGreenDark)
                        .pressable { onAdd() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (photos.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(Dimens.ItemCorner))
                    .background(PageBackground)
                    .pressable { onAdd() },
                contentAlignment = Alignment.Center
            ) {
                Text(text = s("点这里从相册选一张"), fontSize = 12.sp, color = TextSecondary)
            }
        } else {
            // 3 列大图网格（最多展示 6 张，更多走查看全部），避免单图时右侧大片空白
            val shown = photos.take(6)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shown.chunked(3).forEach { rowPhotos ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowPhotos.forEach { photo ->
                            ProgressPhotoThumb(
                                photo = photo,
                                modifier = Modifier.weight(1f),
                                onClick = onViewAll,
                                onDelete = { onDelete(photo.id) }
                            )
                        }
                        repeat(3 - rowPhotos.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProgressPhotoThumb(
    photo: com.qingji.app.data.local.entity.ProgressPhoto,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(Dimens.ItemCorner))
                .background(PageBackground)
                .combinedClickable(onClick = onClick, onLongClick = onDelete)
        ) {
            coil.compose.AsyncImage(
                model = java.io.File(photo.path),
                contentDescription = s("进度照片"),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000))
                    .combinedClickable(onClick = onDelete, onLongClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                Text(text = "×", fontSize = 11.sp, color = Color.White)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${photo.date.year}/${photo.date.monthValue}/${photo.date.dayOfMonth}",
            fontSize = 11.sp,
            color = TextSecondary,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}
