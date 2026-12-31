package org.nicotine_plus.nicodroid.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.nicotine_plus.nicodroid.protocol.SlskClient
import org.nicotine_plus.nicodroid.protocol.SlskState
import org.nicotine_plus.nicodroid.ui.components.*
import org.nicotine_plus.nicodroid.ui.theme.LocalAdwaita
import org.nicotine_plus.nicodroid.ui.theme.NicoColors

@Composable
fun BuddiesScreen(
    state: SlskState,
    onOpenUserProfile: (String) -> Unit,
    onNavigatePrivate: (String) -> Unit
) {
    val palette = LocalAdwaita.current
    var buddyInput by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().background(palette.windowBg)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(palette.headerBar).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = buddyInput,
                onValueChange = { buddyInput = it },
                placeholder = { Text("Add buddy...", fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { SlskClient.addBuddy(buddyInput); buddyInput = "" }),
                modifier = Modifier.weight(1f)
            )
            Button(onClick = { SlskClient.addBuddy(buddyInput); buddyInput = "" }) {
                Text("Add", fontSize = 12.sp)
            }
        }

        if (state.buddies.isEmpty()) {
            AdwaitaEmptyState(
                icon = Icons.Default.People,
                title = "Buddies",
                description = "Add users as buddies to share specific folders with them and receive notifications when they are online"
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(state.buddies, key = { it.username }) { b ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.cardSurface)
                            .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                            .clickable { onOpenUserProfile(b.username) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusDot(b.status, 10)
                            Column {
                                Text(b.username, color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                if (b.filesCount > 0 || b.avgSpeed > 0) {
                                    Text(
                                        text = "${b.dirsCount} dirs • ${b.filesCount} files • ${formatSpeed(b.avgSpeed)}",
                                        color = palette.textDim,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                        Row {
                            IconButton(onClick = { onNavigatePrivate(b.username) }) { Icon(Icons.Default.Mail, "PM", tint = palette.accentSecondary) }
                            IconButton(onClick = { onOpenUserProfile(b.username) }) { Icon(Icons.Default.FolderOpen, "Profile & Files", tint = palette.accent) }
                            IconButton(onClick = { SlskClient.removeBuddy(b.username) }) { Icon(Icons.Default.Delete, "Remove", tint = NicoColors.Offline) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InterestsScreen(
    state: SlskState,
    onOpenUserProfile: (String) -> Unit,
    onSearchItem: (String) -> Unit
) {
    val palette = LocalAdwaita.current
    var likeInput by remember { mutableStateOf("") }
    var dislikeInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(palette.windowBg).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Things I Like", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = likeInput,
                    onValueChange = { likeInput = it },
                    placeholder = { Text("Add interest...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = { SlskClient.addLike(likeInput); likeInput = "" }) { Text("Add") }
            }
        }
        items(state.likes) { item ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(item, color = palette.textPrimary)
                IconButton(onClick = { SlskClient.removeLike(item) }) { Icon(Icons.Default.Close, null, tint = palette.textDim) }
            }
        }
        item {
            HorizontalDivider(color = palette.border)
            Text("Things I Dislike", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = dislikeInput,
                    onValueChange = { dislikeInput = it },
                    placeholder = { Text("Add dislike...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = { SlskClient.addDislike(dislikeInput); dislikeInput = "" }) { Text("Add") }
            }
        }
        items(state.dislikes) { item ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(item, color = palette.textPrimary)
                IconButton(onClick = { SlskClient.removeDislike(item) }) { Icon(Icons.Default.Close, null, tint = palette.textDim) }
            }
        }
        item {
            HorizontalDivider(color = palette.border)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Recommendations & Similar Users", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Button(onClick = { SlskClient.refreshRecommendations() }) { Text("Refresh") }
            }
        }
        items(state.recommendations) { (item, score) ->
            Text(
                text = "• $item ($score)",
                color = palette.accentSecondary,
                fontSize = 13.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSearchItem(item) }
                    .padding(vertical = 4.dp)
            )
        }
        if (state.similarUsers.isNotEmpty()) {
            item {
                HorizontalDivider(color = palette.border)
                Text("Similar Users", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = palette.textPrimary)
            }
            items(state.similarUsers) { (user, score) ->
                Text(
                    text = "• $user ($score)",
                    color = palette.accentSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenUserProfile(user) }
                        .padding(vertical = 4.dp)
                )
            }
        }
    }
}
