package com.tutpro.baresip.plus

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils.isToday
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import coil.compose.AsyncImage
import com.tutpro.baresip.plus.BaresipService.Companion.circleGreen
import com.tutpro.baresip.plus.BaresipService.Companion.colorblind
import com.tutpro.baresip.plus.CustomElements.AlertDialog
import com.tutpro.baresip.plus.CustomElements.verticalScrollbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.String.format
import java.text.DateFormat
import java.util.GregorianCalendar

fun NavGraphBuilder.chatScreenRoute(navController: NavController, viewModel: ViewModel) {
    composable(
        route = "chat/{aor}/{peer}",
        arguments = listOf(
            navArgument("aor") { type = NavType.StringType },
            navArgument("peer") { type = NavType.StringType }
        )
    ) { backStackEntry ->
        val aor = backStackEntry.arguments?.getString("aor")!!
        val peerUri = backStackEntry.arguments?.getString("peer")!!
        ChatScreen(
            navController = navController,
            viewModel = viewModel,
            account = Account.ofAor(aor)!!,
            peerUri = peerUri
        )
    }
}

@Composable
private fun ChatScreen(
    navController: NavController,
    viewModel: ViewModel,
    account: Account,
    peerUri: String
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val ctx = LocalContext.current

    val aor = account.aor

    var chatMessages by remember(aor, peerUri) { mutableStateOf<List<Message>>(emptyList()) }
    val loadScope = rememberCoroutineScope()   // HHPhone: SIM-беседа читается из системной базы — не в главном потоке
    // отправка SMS меняет базу 3–4 раза подряд (outbox → sent → отчёт): прежнюю загрузку отменяем, всплеск сливаем в одну
    val loadJob = remember(aor, peerUri) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val loadChat = {
        loadJob.value?.cancel()
        loadJob.value = loadScope.launch {
            kotlinx.coroutines.delay(150)
            chatMessages = withContext(Dispatchers.IO) { loadPeerMessages(ctx, aor, peerUri) }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                Log.d(TAG, "Resumed to ChatScreen for AOR: $aor peer $peerUri")
                loadChat()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var areMessagesLoaded by remember(aor, peerUri) { mutableStateOf(false) }
    val reply = remember(aor, peerUri) { mutableStateOf<String?>(null) }   // HHPhone: «Ответить» — цитата в поле ввода

    val reloadMessages = {
        Log.d(TAG, "Reloading messages for $aor peer $peerUri")
        val serviceIntent = Intent(ctx, BaresipService::class.java)
        serviceIntent.action = "Clear Unread"
        serviceIntent.putExtra("uap", account.accp)
        serviceIntent.putExtra("peer", peerUri)
        ctx.startService(serviceIntent)
        Message.updateMessagesFromPearRead(aor, peerUri)
        if (aor == HHSms.MOBILE) loadScope.launch(Dispatchers.IO) { HHSms.markRead(ctx, peerUri) }
        account.unreadMessages = Message.unreadMessages(aor)
        loadChat()
        if (!areMessagesLoaded) areMessagesLoaded = true
    }

    val addMessage = { newMessage: Message ->
        chatMessages = listOf(newMessage) + chatMessages
    }

    DisposableEffect(key1 = lifecycleOwner, key2 = account.aor, key3 = peerUri) {
        val messagesObserver = Observer<Long> { timestamp ->
            Log.d(TAG, "Message update received via LiveData for $peerUri, timestamp: $timestamp")
            reloadMessages()
        }
        reloadMessages() // Initial load
        Log.d(TAG, "Observing message updates for $peerUri")
        BaresipService.messageUpdate.observe(lifecycleOwner, messagesObserver)
        val smsOff = if (aor == HHSms.MOBILE) HHSms.observe(ctx) { reloadMessages() } else { {} }
        onDispose {
            smsOff()
            Log.d(TAG, "Removing message observer for $peerUri")
            BaresipService.messageUpdate.removeObserver(messagesObserver)
        }
    }

    BackHandler(enabled = true) {
        navController.navigateUp()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
                Spacer(Modifier.statusBarsPadding())
                TopAppBar(navController, viewModel, account, peerUri, chatMessages.size)
            }
        },
        bottomBar = {
            NewMessage(
                viewModel = viewModel,
                account = account,
                peerUri = peerUri,
                addMessage = addMessage,
                reply = reply
            )
        },
        content = { contentPadding ->
            if (areMessagesLoaded)
                ChatContent(
                    contentPadding,
                    account, peerUri,
                    chatMessages,
                    reloadMessages,
                    reply
                )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopAppBar(
    navController: NavController,
    viewModel: ViewModel,
    account: Account,
    peerUri: String,
    loaded: Int = 0
) {
    val ctx = LocalContext.current
    val aor = account.aor
    // участники группы известны после чтения беседы — имя пересчитывается, когда сообщения загрузились
    val groupName = if (HHSms.isGroup(peerUri)) remember(loaded) { hhName(peerUri) } else ""
    TopAppBar(
        title = {
            Text(
                text = format(
                    stringResource(R.string.chat_with),
                    if (HHSms.isGroup(peerUri)) groupName else Utils.friendlyUri(   // HHPhone: группа — участники
                        uri = peerUri,
                        account = account,
                        anonymous = stringResource(R.string.anonymous),
                        unknown = stringResource(R.string.unknown)
                    )
                ),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = hhHeader,
            navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
            titleContentColor = MaterialTheme.colorScheme.onPrimary,
            actionIconContentColor = MaterialTheme.colorScheme.onPrimary
        ),
        navigationIcon = {
            IconButton(
                onClick = {
                    navController.navigateUp()
                }
            ) {
                Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
        },
        windowInsets = WindowInsets(0, 0, 0, 0),
        actions = {
            if (!account.isMobile)
                IconButton(
                    onClick = {
                        val ua = UserAgent.ofAor(account.aor)
                        if (ua != null) {
                            val intent = Intent(ctx, MainActivity::class.java)
                            intent.putExtra("uap", ua.uap)
                            intent.putExtra("peer", peerUri)
                            handleIntent(ctx, viewModel, intent, "video call")
                            navController.navigate("main") {
                                popUpTo("main")
                                launchSingleTop = true
                            }
                        }
                        else
                            Log.w(TAG, "Video Call button onClick listener did not find UA for $aor")
                    }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Videocam,
                        modifier = Modifier.size(36.dp),
                        contentDescription = "Video Call",
                    )
                }
            if (!HHSms.isGroup(peerUri)) IconButton(   // группе не позвонить
                onClick = {
                    val ua = UserAgent.ofAor(account.aor)
                    if (ua != null) {
                        val callIntent = Intent(ctx, MainActivity::class.java)
                            .putExtra("uap", ua.uap)
                            .putExtra("peer", peerUri)
                        handleIntent(ctx, viewModel, callIntent, "call")
                        navController.navigate("main") {
                            popUpTo("main")
                            launchSingleTop = true
                        }
                    }
                    else
                        Log.w(TAG, "Call button onClick listener did not find UA for $aor")
                }
            ) {
                Icon(imageVector = Icons.Filled.Call, contentDescription = "Call")
            }
            val contact = Contact.findContact(peerUri)
            if (contact != null && contact is Contact.BaresipContact && contact.email.isNotEmpty())
                IconButton(
                    onClick = {
                        val ua = UserAgent.ofAor(account.aor)
                        if (ua != null) {
                            val contact = Contact.findContact(peerUri)
                            if (contact != null && contact is Contact.BaresipContact &&
                                    contact.email.isNotEmpty()) {
                                val emailIntent = Intent(Intent.ACTION_SENDTO).apply {
                                    data = "mailto:${contact.email}".toUri()
                                }
                                try {
                                    ctx.startActivity(emailIntent)
                                } catch (e: Exception) {
                                    Log.e(TAG, "Failed to start email activity: ${e.message}")
                                }
                            }
                        }
                        else
                            Log.w(TAG, "Call button onClick listener did not find UA for $aor")
                    }
                ) {
                    Icon(imageVector = Icons.Outlined.Email, contentDescription = "Email")
                }
        }
    )
}

@Composable
private fun ChatContent(
    contentPadding: PaddingValues,
    account: Account,
    peerUri: String,
    messages: List<Message>,
    onMessageDeleted: () -> Unit,
    reply: MutableState<String?>
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(contentPadding),
        verticalArrangement = Arrangement.Bottom
    ) {
        Account(account)
        Spacer(modifier = Modifier.weight(1f))
        Messages(account, peerUri, messages, onMessageDeleted, reply)
    }
}

@Composable
private fun Account(account: Account) {
    Text(
        text = stringResource(R.string.account) + " " + account.text(),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun Messages(
    account: Account,
    peerUri: String,
    messages: List<Message>,
    onMessageDeleted: () -> Unit,
    reply: MutableState<String?>
) {
    // Групповой MMS: отправитель каждого входящего уже в теле ("Имя: текст"), а сырой "mms:<thread>" подписью не нужен.
    val peerName = if (HHSms.isGroup(peerUri)) "" else Utils.friendlyUri(
        uri = peerUri,
        account = account,
        anonymous = stringResource(R.string.anonymous),
        unknown = stringResource(R.string.unknown)
    )

    val shortMessageQuestion = stringResource(R.string.short_message_question)
    val deleteString = stringResource(R.string.delete)
    val copyString = stringResource(R.string.hh_copy_text)
    val replyString = stringResource(R.string.hh_reply)
    val ctx = LocalContext.current

    val showDialog = remember { mutableStateOf(false) }
    val dialogMessage = remember { mutableStateOf("") }
    val secondButtonText = remember { mutableStateOf("") }
    val secondAction = remember { mutableStateOf({}) }
    val lastButtonText = remember { mutableStateOf("") }
    val lastAction = remember { mutableStateOf({}) }

    AlertDialog(
        showDialog = showDialog,
        title = stringResource(R.string.confirmation),
        message = dialogMessage.value,
        firstButtonText = stringResource(R.string.cancel),
        secondButtonText = secondButtonText.value,
        onSecondClicked = secondAction.value,
        lastButtonText = lastButtonText.value,
        onLastClicked = lastAction.value,
    )

    val lazyListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(messages) {
        // Scroll to the bottom when new messages are added
        if (messages.isNotEmpty()) coroutineScope.launch { lazyListState.scrollToItem(0) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 2.dp)
            .verticalScrollbar(state = lazyListState)
            .background(MaterialTheme.colorScheme.background),
        reverseLayout = true,
        state = lazyListState,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(
            items = messages,
            // SMS/MMS — по id строки: новое сообщение не пересоздаёт все пузыри (индекс сдвигается у всех)
            key = { index, message -> if (message.smsId != 0L) "s${message.smsId}" else "${message.timeStamp}:$index" }
        ) { _, message ->
            val down = message.direction == MESSAGE_DOWN
            val sender: String = if (down)
                peerName
            else if (BaresipService.uas.value.size == 1)
                stringResource(R.string.you)
            else
                account.text()
            var info: String
            val cal = GregorianCalendar()
            cal.timeInMillis = message.timeStamp
            val fmt: DateFormat = if (isToday(message.timeStamp))
                DateFormat.getTimeInstance(DateFormat.SHORT)
            else
                DateFormat.getDateInstance(DateFormat.SHORT)
            info = fmt.format(cal.time)
            if (info.length < 6) info = "${stringResource(R.string.today)} $info"
            if (message.direction == MESSAGE_UP_FAIL) {
                info = if (message.responseCode != 0)
                    "$info - ${stringResource(R.string.message_failed)}: " + "${message.responseCode} ${message.responseReason}"
                else
                    "$info - ${stringResource(R.string.sending_failed)}"
            }
            val menu = remember { mutableStateOf(false) }   // HHPhone: долгое нажатие — меню; по тапу ничего не удаляется
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 12.dp)
            ) {
                CustomElements.DropdownMenu(expanded = menu.value, onDismissRequest = { menu.value = false },
                    items = listOf(replyString, copyString, deleteString)) { item ->
                    menu.value = false
                    if (item == replyString) { reply.value = HHMsgLogic.quote(message.message); return@DropdownMenu }
                    if (item == copyString) { hhCopy(ctx, message.message); return@DropdownMenu }
                        dialogMessage.value = shortMessageQuestion
                        secondButtonText.value = ""
                        lastButtonText.value = deleteString
                        lastAction.value = {
                            if (message.smsId != 0L) {
                                if (!HHSms.isDefault(ctx))   // провайдер молча игнорирует удаление не SMS-приложению — ничего не трогаем
                                    Toast.makeText(ctx, ctx.getString(R.string.hh_sms_delete_role), Toast.LENGTH_LONG).show()
                                else {
                                    HHSms.delete(ctx, message.smsId)
                                    BaresipService.messages.filter { it.aor == HHSms.MOBILE && it.message == message.message &&
                                        HHUiLogic.samePhone(it.peerUri, message.peerUri) &&
                                        kotlin.math.abs(it.timeStamp - message.timeStamp) < 300_000 }.forEach { it.delete() }
                                }
                            }
                            else message.delete()
                            onMessageDeleted()
                        }
                        showDialog.value = true
                }
                CustomElements.Button(
                    onClick = {},
                    onLongClick = { menu.value = true },
                    shape = if (message.direction == MESSAGE_DOWN)
                        RoundedCornerShape(50.dp, 20.dp, 20.dp, 10.dp)
                    else
                        RoundedCornerShape(20.dp, 10.dp, 50.dp, 20.dp),
                    color =
                        if (message.direction == MESSAGE_DOWN)
                            MaterialTheme.colorScheme.secondaryContainer
                        else
                            MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight()
                        .padding(
                            start = if (message.direction == MESSAGE_DOWN) 0.dp else 24.dp,
                            end = if (message.direction == MESSAGE_DOWN) 24.dp else 0.dp
                        )
                ) {
                    Column {
                        val textColor = if (message.direction == MESSAGE_DOWN)
                            MaterialTheme.colorScheme.onSecondaryContainer
                        else
                            MaterialTheme.colorScheme.onPrimaryContainer
                        Row {
                            Text(text = sender, fontSize = 12.sp, color = textColor)
                            Spacer(modifier = Modifier.weight(1f))
                            Text(text = info, fontSize = 12.sp, color = textColor)
                            if (message.mark.isNotEmpty())   // HHPhone: отправлено / доставлено / ошибка
                                Text(text = " " + message.mark, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                    color = if (message.mark == "!") MaterialTheme.colorScheme.error else textColor)
                        }
                        Row {   // без SelectionContainer: он перехватывает долгое нажатие; копирование — в меню
                            HHMessageText(message.message, textColor, message.direction == MESSAGE_DOWN && message.new)
                        }
                        if (down) HHMsgLogic.otpCode(message.message)?.let { code ->   // одноразовый код — одной кнопкой
                            val copied = stringResource(R.string.hh_code_copied)
                            androidx.compose.material3.TextButton(onClick = {
                                hhCopy(ctx, code); Toast.makeText(ctx, copied, Toast.LENGTH_SHORT).show()
                            }) { Text(stringResource(R.string.hh_copy_code, code), color = textColor, fontWeight = FontWeight.Medium) }
                        }
                        if (message.images.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            message.images.forEach { imageUri ->
                                AsyncImage(
                                    model = imageUri,
                                    contentDescription = "MMS Image Attachment",
                                    modifier = Modifier
                                        .padding(vertical = 4.dp)
                                        .sizeIn(maxWidth = 200.dp, maxHeight = 200.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewMessage(
    viewModel: ViewModel,
    account: Account,
    peerUri: String,
    addMessage: (message: Message) -> Unit,
    reply: MutableState<String?>
) {
    val ctx = LocalContext.current
    val aor = account.aor
    val ua = UserAgent.ofAor(aor)!!
    val coroutineScope = rememberCoroutineScope()

    val newMessage = rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(viewModel.getAorPeerMessage(aor, peerUri)))
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(reply.value) {   // «Ответить»: цитата в начало поля, курсор в конец, клавиатура
        val q = reply.value ?: return@LaunchedEffect
        val t = q + newMessage.value.text
        newMessage.value = TextFieldValue(t, androidx.compose.ui.text.TextRange(t.length))
        viewModel.updateAorPeerMessage(aor, peerUri, t)
        reply.value = null
        try { focusRequester.requestFocus() } catch (e: IllegalStateException) { Log.w(TAG, "reply focus: $e") }
    }

    val attachedImages = remember { mutableStateListOf<Uri>() }
    val photoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(5)
    ) { uris ->
        if (uris.isNotEmpty()) {
            // Add new images to the list, respecting the limit if desired
            attachedImages.addAll(uris)
            Log.d(TAG, "Added ${uris.size} images to attachment list")
        }
    }

    val showDialog = remember { mutableStateOf(false) }
    val dialogMessage = remember { mutableStateOf("") }

    val messageFailed = stringResource(R.string.message_failed)
    val noTelephonyProvider = stringResource(R.string.no_telephony_provider)

    AlertDialog(
        showDialog = showDialog,
        title = stringResource(R.string.notice),
        message = dialogMessage.value,
        lastButtonText = stringResource(R.string.ok),
    )

    Column(modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        if (attachedImages.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(attachedImages) { uri ->
                    Box(modifier = Modifier.padding(top = 4.dp, end = 4.dp)) {
                        AsyncImage(
                            model = uri,
                            contentDescription = null,
                            modifier = Modifier
                                .size(60.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Icon(
                            imageVector = Icons.Filled.Cancel,
                            contentDescription = "Remove",
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(20.dp)
                                .offset(x = 8.dp, y = (-8).dp)
                                .clickable { attachedImages.remove(uri) },
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            val keyboardController = LocalSoftwareKeyboardController.current
            var oneLineHeight by remember { mutableIntStateOf(0) }
            var fieldHeight by remember { mutableIntStateOf(0) }
            val isMultiline = oneLineHeight in 1..<fieldHeight

            OutlinedTextField(
                value = newMessage.value,
                onValueChange = {
                    newMessage.value = it
                    viewModel.updateAorPeerMessage(aor, peerUri, it.text)
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .focusRequester(focusRequester)
                    .onSizeChanged { size ->
                        fieldHeight = size.height
                        // Capture the normal one-line height.
                        if (newMessage.value.text.isEmpty()) {
                            oneLineHeight = size.height
                        }
                    },

                singleLine = false,
                maxLines = 5,
                trailingIcon = {
                    CompositionLocalProvider(
                        LocalMinimumInteractiveComponentSize provides 0.dp
                    ) {
                        if (isMultiline)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                if (newMessage.value.text.isNotEmpty()) {
                                    ClearButton(
                                        onClick = {
                                            newMessage.value = TextFieldValue("")
                                            viewModel.updateAorPeerMessage(aor, peerUri, "")
                                        }
                                    )
                                }
                                if (ua.account.isMobile)
                                    AttachButton(
                                        attachedImages = attachedImages,
                                        onClick = {
                                            photoLauncher.launch(
                                                PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                                )
                                            )
                                        }
                                    )
                            }
                        else
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                if (newMessage.value.text.isNotEmpty()) {
                                    ClearButton(
                                        onClick = {
                                            newMessage.value = TextFieldValue("")
                                            viewModel.updateAorPeerMessage(aor, peerUri, "")
                                        }
                                    )
                                }
                                if (ua.account.isMobile)
                                    AttachButton(
                                        attachedImages = attachedImages,
                                        onClick = {
                                            photoLauncher.launch(
                                                PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                                )
                                            )
                                        }
                                    )
                            }
                    }
                },
                placeholder = {
                    Text(stringResource(R.string.new_message))
                },
                label = {
                    Text(stringResource(R.string.new_message))
                },
                textStyle = TextStyle(fontSize = 18.sp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    keyboardType = KeyboardType.Text,
                    autoCorrectEnabled = true
                )
            )

            LaunchedEffect(Unit) {
                if (newMessage.value.text.isNotEmpty()) focusRequester.requestFocus()
            }

            SmallFloatingActionButton(
                modifier = Modifier.offset(y = 2.dp),
                onClick = {
                    val msgText = newMessage.value.text
                    if (HHSms.isGroup(peerUri)) {   // ответ в групповую MMS-беседу — вне объёма 0.8.0
                        Toast.makeText(ctx, ctx.getString(R.string.hh_group_reply), Toast.LENGTH_LONG).show()
                    }
                    else if (msgText.isNotEmpty() || attachedImages.isNotEmpty()) {
                        keyboardController?.hide()
                        val time = System.currentTimeMillis()

                        // Copy attached images to internal storage to ensure persistence
                        val copiedImages = mutableListOf<String>()
                        val imagesDir = File(ctx.filesDir, "mms_images")
                        attachedImages.forEachIndexed { index, uri ->
                            val fileName = "mms_outgoing_${time}_$index.jpg"
                            Utils.copyUriToInternalStorage(ctx, uri, imagesDir, fileName)?.let { path ->
                                copiedImages.add(path)
                            }
                        }

                        val msg = Message(
                            aor,
                            peerUri,
                            msgText,
                            time,
                            MESSAGE_UP_WAIT,
                            0,
                            "",
                            false,
                            copiedImages
                        )
                        msg.add()
                        addMessage(msg)

                        // Clear attachments after sending
                        attachedImages.clear()
                        newMessage.value = TextFieldValue("")
                        viewModel.updateAorPeerMessage(aor, peerUri, "")

                        if (ua.account.isMobile) {
                            if (ua.status != circleGreen.getValue(colorblind)) {
                                dialogMessage.value = Utils.mobileStatusMessage(ctx, ua.status)
                                showDialog.value = true
                            }
                            else {
                                // Implement MMS Sending
                                val destination = Utils.uriUserPart(peerUri).removeSuffix("/")
                                when {
                                    copiedImages.isNotEmpty() ->
                                        coroutineScope.launch {
                                            if (Utils.sendMms(ctx, aor, destination, msgText, copiedImages, time))
                                                msg.direction = MESSAGE_UP_WAIT
                                            else {
                                                Toast.makeText(ctx, "$messageFailed!", Toast.LENGTH_SHORT).show()
                                                msg.direction = MESSAGE_UP_FAIL
                                                msg.responseReason = messageFailed
                                            }
                                            Message.updateMessageStatus(aor, time, msg.direction, msg.responseReason)
                                        }
                                    Utils.sendSms(ctx, destination, msgText) ->
                                        msg.direction = MESSAGE_UP
                                    else -> {
                                        Toast.makeText(ctx, "$messageFailed!", Toast.LENGTH_SHORT).show()
                                        msg.direction = MESSAGE_UP_FAIL
                                        msg.responseReason = messageFailed
                                    }
                                }
                            }
                        }
                        else {
                            // SIP message sending
                            val msgUri = if (Utils.isTelUri(peerUri)) {
                                if (ua.account.telProvider == "") {
                                    dialogMessage.value = String.format(noTelephonyProvider, Utils.plainAor(aor))
                                    showDialog.value = true
                                    ""
                                }
                                else
                                    Utils.telToSip(peerUri, ua.account)
                            }
                            else
                                peerUri

                            if (msgUri.isNotEmpty() && Api.message_send(ua.uap, msgUri, msgText, time.toString()) != 0) {
                                Toast.makeText(ctx, "$messageFailed!", Toast.LENGTH_SHORT).show()
                                msg.direction = MESSAGE_UP_FAIL
                                msg.responseReason = messageFailed
                            }
                        }
                    }
                },
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    modifier = Modifier.size(28.dp),
                    contentDescription = stringResource(R.string.add)
                )
            }
        }
    }
}

@Composable
private fun ClearButton(
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Clear,
            contentDescription = "Clear",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AttachButton(
    attachedImages: List<*>,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.Image,
            contentDescription = "Attach",
            tint = if (attachedImages.isNotEmpty()) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

private fun loadPeerMessages(ctx: Context, aor: String, peerUri: String): List<Message> {
    val res = mutableListOf<Message>()
    for (m in BaresipService.messages.reversed())
        if ((m.aor == aor) && (m.peerUri == peerUri)) res.add(m)
    if (aor != HHSms.MOBILE || !HHSms.canRead(ctx)) return res
    // HHPhone, SIM: переписка из системной базы + свои сообщения без пары в системе (MMS с картинками,
    // неотправленные, не попавшие в базу); пара — тот же текст ±5 мин (у входящих время приёма ≠ времени отправки)
    val sys = HHSms.thread(ctx, peerUri)
    // пара в системе: тот же текст или обе с картинками (MMS), ±5 мин
    val own = res.filter { m -> sys.none { (it.message == m.message || (it.images.isNotEmpty() && m.images.isNotEmpty())) &&
        kotlin.math.abs(it.timeStamp - m.timeStamp) < 300_000 } }
    return (sys + own).sortedByDescending { it.timeStamp }
}
