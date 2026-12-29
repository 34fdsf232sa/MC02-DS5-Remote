package com.mc02.balance.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mc02.balance.ui.components.Mc02Haptics
import com.mc02.balance.ui.components.PixelNumeral
import com.mc02.balance.ui.components.PressInvertIndication
import com.mc02.balance.ui.theme.Mc02Dimens
import com.mc02.balance.ui.theme.Mc02TextStyles
import com.mc02.balance.ui.theme.Mc02Theme

data class NavTab(
    val index: String,
    val label: String,
    val enLabel: String
)

val NAV_TABS: List<NavTab> = listOf(
    NavTab("01", "链路", "LINK"),
    NavTab("02", "键位", "MAP"),
    NavTab("03", "姿态", "POSE"),
    NavTab("04", "示波", "SCOPE"),
    NavTab("05", "策略", "POLICY"),
    NavTab("06", "记录", "REC")
)

/**
 * Calm Swiss/Braun 6-column bottom navigation dock:
 * single top hairline divider, 2.dp monochrome active indicator bar, and 5x7 dot-matrix indices.
 */
@Composable
fun IndexedDock(
    tabs: List<NavTab>,
    currentTab: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(p.surface)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(thickness = hairline, color = p.matrixLine)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                val isSelected = currentTab == idx
                val interactionSource = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (isSelected) p.surfaceRaised else Color.Transparent)
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                            contentDescription = "${tab.index} ${tab.label}"
                        }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = PressInvertIndication(p.ink),
                            onClick = {
                                Mc02Haptics.tap(context, view, haptics)
                                onSelect(idx)
                            }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.72f)
                            .height(3.dp)
                            .background(if (isSelected) p.spot else Color.Transparent)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        PixelNumeral(
                            text = tab.index,
                            cell = 2.5.dp,
                            color = when {
                                isSelected && p.isDark -> p.spot
                                isSelected -> p.ink
                                else -> p.ink3
                            }
                        )
                        Text(
                            text = tab.label,
                            color = if (isSelected) p.ink else p.ink2,
                            style = Mc02TextStyles.labelUi.copy(
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                            ),
                            maxLines = 1,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Landscape / Tablet vertical navigation rail replacing [IndexedDock] in Medium & Expanded widths.
 */
@Composable
fun IndexedNavRail(
    tabs: List<NavTab>,
    currentTab: Int,
    onSelect: (Int) -> Unit,
    showEnLabel: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = Mc02Theme.palette
    val hairline = Mc02Dimens.hairlineDp()
    val railWidth = if (showEnLabel) 96.dp else 72.dp
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current

    Row(
        modifier = modifier
            .width(railWidth)
            .fillMaxHeight()
            .background(p.surface)
            .navigationBarsPadding()
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            val minTabHeight = 56.dp
            val tabCount = tabs.size.coerceAtLeast(1)
            val needsScroll = maxHeight < minTabHeight * tabCount
            val tabHeight = (maxHeight / tabCount).coerceAtLeast(minTabHeight)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (needsScroll) {
                            Modifier.verticalScroll(rememberScrollState())
                        } else {
                            Modifier.fillMaxHeight()
                        }
                    )
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val isSelected = currentTab == idx
                    val interactionSource = remember { MutableInteractionSource() }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(tabHeight)
                            .heightIn(min = minTabHeight)
                            .semantics {
                                role = Role.Tab
                                selected = isSelected
                                contentDescription = "${tab.index} ${tab.label}"
                            }
                            .clickable(
                                interactionSource = interactionSource,
                                indication = PressInvertIndication(p.ink),
                                onClick = {
                                    Mc02Haptics.tap(context, view, haptics)
                                    onSelect(idx)
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(if (isSelected) p.spot else Color.Transparent)
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            PixelNumeral(
                                text = tab.index,
                                cell = 2.5.dp,
                                color = when {
                                    isSelected && p.isDark -> p.spot
                                    isSelected -> p.ink
                                    else -> p.ink3
                                }
                            )
                            Text(
                                text = tab.label,
                                color = if (isSelected) p.ink else p.ink2,
                                style = Mc02TextStyles.labelUi.copy(
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                ),
                                maxLines = 1,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            if (showEnLabel) {
                                Text(
                                    text = tab.enLabel,
                                    color = if (isSelected) p.ink2 else p.ink3,
                                    style = Mc02TextStyles.microLabel.copy(fontSize = 8.5.sp),
                                    maxLines = 1,
                                    modifier = Modifier.padding(top = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .width(hairline)
                .fillMaxHeight()
                .background(p.matrixLine)
        )
    }
}
