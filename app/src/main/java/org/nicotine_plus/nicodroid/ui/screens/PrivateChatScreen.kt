package org.nicotine_plus.nicodroid.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.nicotine_plus.nicodroid.protocol.SlskClient
import org.nicotine_plus.nicodroid.protocol.SlskState
import org.nicotine_plus.nicodroid.protocol.UserStatus
import org.nicotine_plus.nicodroid.ui.components.AdwaitaEmptyState
import org.nicotine_plus.nicodroid.ui.components.ClosableTabStrip
import org.nicotine_plus.nicodroid.ui.components.StatusDot
import org.nicotine_plus.nicodroid.ui.components.formatTime
import org.nicotine_plus.nicodroid.ui.theme.LocalAdwaita
import org.nicotine_plus.nicodroid.ui.theme.NicoColors

@Composable
fun PrivateChatScreen(
    state: SlskState,
    onOpenUserProfile: (String) -> Unit
) {
    val palette = LocalAdwaita.current
    var userInput by remember { mutableStateOf("") }
    var msgInput by remember { mutableStateOf("") }

    val activeChat = state.privateChats.firstOrNull { it.username == state.activePrivateUser }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.windowBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.headerBar)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = userInput,
                onValueChange = { userInput = it },
                placeholder = { Text("Message user...", fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    SlskClient.openPrivateChat(userInput)
                    userInput = ""
                }),
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                SlskClient.openPrivateChat(userInput)
                userInput = ""
            }) {
                Text("Open", fontSize = 12.sp)
            }
        }

        ClosableTabStrip(
            items = state.privateChats,
            selectedKey = state.activePrivateUser,
            keyOf = { it.username },
            labelOf = { if (it.unreadCount > 0) "${it.username} (${it.unreadCount})" else it.username },
            onSelect = { SlskClient.openPrivateChat(it.username) },
            onClose = { SlskClient.closePrivateChat(it.username) },
            leadingDotColor = {
                when (it.status) {
                    UserStatus.ONLINE -> NicoColors.Online
                    UserStatus.AWAY -> NicoColors.Away
                    UserStatus.OFFLINE -> NicoColors.Offline
                }
            }
        )

        if (activeChat == null) {
            AdwaitaEmptyState(
                icon = Icons.Default.MailOutline,
                title = "Private Chat",
                description = "Enter a username to send a private message to them in private"
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.cardSurface)
                    .clickable { onOpenUserProfile(activeChat.username) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusDot(activeChat.status, 9)
                    Text(activeChat.username, color = palette.accentSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Text("Profile & Files ›", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(activeChat.messages, key = { it.id }) { m ->
                    val line = buildAnnotatedString {
                        withStyle(SpanStyle(color = palette.textDim, fontSize = 11.sp)) {
                            append("[${formatTime(m.timestamp)}] ")
                        }
                        withStyle(
                            SpanStyle(
                                color = if (m.isOwn) palette.accent else palette.accentSecondary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                        ) {
                            append("<${m.username}> ")
                        }
                        withStyle(SpanStyle(color = palette.textPrimary, fontSize = 13.sp)) {
                            append(m.text)
                        }
                    }
                    Text(text = line)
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
                    placeholder = { Text("Message ${activeChat.username}...", fontSize = 13.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        SlskClient.sendPrivateMessage(activeChat.username, msgInput)
                        msgInput = ""
                    }),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    SlskClient.sendPrivateMessage(activeChat.username, msgInput)
                    msgInput = ""
                }) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = palette.accent)
                }
            }
        }
    }
}
