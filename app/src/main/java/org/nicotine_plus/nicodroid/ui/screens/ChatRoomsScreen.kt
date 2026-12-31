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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.nicotine_plus.nicodroid.protocol.SlskClient
import org.nicotine_plus.nicodroid.protocol.SlskState
import org.nicotine_plus.nicodroid.ui.components.AdwaitaEmptyState
import org.nicotine_plus.nicodroid.ui.components.ClosableTabStrip
import org.nicotine_plus.nicodroid.ui.components.formatTime
import org.nicotine_plus.nicodroid.ui.theme.LocalAdwaita

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoomsScreen(
    state: SlskState,
    onOpenUserProfile: (String) -> Unit
) {
    val palette = LocalAdwaita.current
    var roomInput by remember { mutableStateOf("") }
    var msgInput by remember { mutableStateOf("") }
    var showAllRooms by remember { mutableStateOf(false) }
    var showRoomUsers by remember { mutableStateOf(false) }

    val activeRoom = state.joinedRooms.firstOrNull { it.name == state.activeRoomName }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.windowBg)
    ) {
        // Join room toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.headerBar)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = roomInput,
                onValueChange = { roomInput = it },
                placeholder = { Text("Join room...", fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    SlskClient.joinRoom(roomInput)
                    roomInput = ""
                }),
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = { showAllRooms = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.List, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("All Rooms", fontSize = 12.sp)
            }
        }

        ClosableTabStrip(
            items = state.joinedRooms,
            selectedKey = state.activeRoomName,
            keyOf = { it.name },
            labelOf = { it.name },
            onSelect = { SlskClient.selectRoom(it.name) },
            onClose = { SlskClient.leaveRoom(it.name) }
        )

        if (activeRoom == null) {
            AdwaitaEmptyState(
                icon = Icons.Default.Forum,
                title = "Chat Rooms",
                description = "Join a room to chat with other online users, or create a private room with restricted access"
            )
        } else {
            if (activeRoom.ticker.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.cardSurface)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = activeRoom.ticker,
                        color = palette.textDim,
                        fontSize = 12.sp,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { showRoomUsers = true }) {
                        Text("${activeRoom.users.size} users", fontSize = 12.sp)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.cardSurface)
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showRoomUsers = true }) {
                        Icon(Icons.Default.Group, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("${activeRoom.users.size} users", fontSize = 12.sp)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(activeRoom.messages, key = { it.id }) { m ->
                    val line = buildAnnotatedString {
                        withStyle(SpanStyle(color = palette.textDim, fontSize = 11.sp)) {
                            append("[${formatTime(m.timestamp)}] ")
                        }
                        if (!m.isSystem) {
                            withStyle(
                                SpanStyle(
                                    color = if (m.isOwn) palette.accent else palette.accentSecondary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            ) {
                                append("<${m.username}> ")
                            }
                        }
                        withStyle(SpanStyle(color = if (m.isSystem) palette.textDim else palette.textPrimary, fontSize = 13.sp)) {
                            append(m.text)
                        }
                    }
                    Text(
                        text = line,
                        modifier = if (!m.isSystem && m.username.isNotBlank()) {
                            Modifier.clickable { onOpenUserProfile(m.username) }
                        } else {
                            Modifier
                        }
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.headerBar)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = msgInput,
                    onValueChange = { msgInput = it },
                    placeholder = { Text("Message ${activeRoom.name}...", fontSize = 13.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        SlskClient.sendRoomMessage(activeRoom.name, msgInput)
                        msgInput = ""
                    }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    SlskClient.sendRoomMessage(activeRoom.name, msgInput)
                    msgInput = ""
                }) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = palette.accent)
                }
            }
        }
    }

    if (showAllRooms) {
        var roomFilter by remember { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { showAllRooms = false }) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("All Rooms (${state.roomsList.size})", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = roomFilter,
                    onValueChange = { roomFilter = it },
                    placeholder = { Text("Filter rooms...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    val list = state.roomsList.filter { it.name.contains(roomFilter, ignoreCase = true) }
                    items(list, key = { it.name }) { r ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    SlskClient.joinRoom(r.name)
                                    showAllRooms = false
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(r.name, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("${r.userCount} users", color = palette.textDim, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    if (showRoomUsers && activeRoom != null) {
        ModalBottomSheet(onDismissRequest = { showRoomUsers = false }) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Users in ${activeRoom.name} (${activeRoom.users.size})", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                    items(activeRoom.users) { u ->
                        Text(
                            text = u,
                            fontSize = 14.sp,
                            color = palette.accentSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showRoomUsers = false
                                    onOpenUserProfile(u)
                                }
                                .padding(vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}
