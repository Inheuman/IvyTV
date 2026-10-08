    Box(Modifier.fillMaxSize()) {
        // Video layer. Must not be wrapped in Crossfade, AnimatedVisibility, or any modifier
        // that changes its composition identity — that would detach the underlying SurfaceView
        // and leave audio playing with a black screen.
        VideoSurface(player)

        // Channel-switch dim overlay. Fades in when the URL changes and out shortly after.
        // Drawn on top of the video, never as a wrapper around it.
        AnimatedVisibility(
            visible = switching,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150))
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)))
        }

        // Buffering spinner, above the video and the dim overlay.
        BufferingOverlay(visible = buffering && !panel)

        if (!panel) {
            Box(
                Modifier.fillMaxSize().focusRequester(root).focusable().onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || panel) return@onKeyEvent false
                    when (e.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (e.nativeKeyEvent.repeatCount == 0) {
                                val target = previewUrl
                                if (banner && target != null && target != current.url) { playingUrl = target; previewUrl = null }
                                else if (banner) panel = true
                                else ping++
                            }
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> { if (banner) switchBy(-1); ping++; true }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> { if (banner) switchBy(1); ping++; true }
                        KeyEvent.KEYCODE_CHANNEL_UP -> { zap(-1); true }
                        KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(1); true }
                        KeyEvent.KEYCODE_DPAD_UP -> { if (banner) browse(-1); ping++; true }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { if (banner) browse(1); ping++; true }
                        else -> false
                    }
                }
            )
        }

        AnimatedVisibility(
            visible = banner && !panel,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
            enter = fadeIn(tween(150)), exit = fadeOut(tween(150))
        ) {
            val shown = channels.firstOrNull { it.url == previewUrl } ?: current
            Footer(shown, queueNow().indexOfFirst { it.url == shown.url } + 1, shown.url != current.url, playingGroup)
        }

        AnimatedVisibility(visible = panel, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
            Row(
                Modifier.fillMaxSize().background(Color.Black)
                    .focusProperties { canFocus = !settingsOpen }
                    .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) activity.tryEmit(Unit); false }
            ) {
                PlaylistColumn(
                    playlists, plIndex,
                    focusSettings = settingsReturn,
                    settingsFocusDone = { settingsReturn = false },
                    onSelect = onSelectPlaylist, onAdd = onAddPlaylist,
                    onOpenSettings = { settingsOpen = true },
                    onAskRemove = { i -> confirmRemove = i; confirmFromList = true; settingsOpen = true }
                )
                ListsColumn(groupNames, group, autoFocusSelected = false, onSelect = { group = it })
                ChannelsColumn(
                    group = group, query = query, onQuery = { query = it },
                    visible = visible, currentUrl = current.url,
                    listState = listState,
                    focusCurrent = paneFocusPending,
                    onFocusDone = { paneFocusPending = false },
                    onPick = { ch ->
                        playingUrl = ch.url
                        queue = visible
                        playingGroup = group
                        prefs.edit().putString("ctx_$pk", if (group == "Search") "All" else group).apply()
                        panel = false
                    }
                )
                InfoColumn()
            }
        }

        AnimatedVisibility(visible = settingsOpen, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
            SettingsWindow(
                prefs, playlists, plIndex, confirmRemove,
                onRefresh = onRefresh,
                onEdit = { onEditPlaylist(plIndex) },
                onAskRemove = { confirmRemove = it },
                onCancel = {
                    confirmRemove = null
                    if (confirmFromList) { confirmFromList = false; settingsOpen = false; settingsReturn = true }
                },
                onConfirm = { i -> confirmRemove = null; confirmFromList = false; settingsOpen = false; onRemovePlaylist(i) },
                onClose = { settingsOpen = false; settingsReturn = true },
                onPlayerSettingsChanged = { playerEpoch++ }
            )
        }
    }
