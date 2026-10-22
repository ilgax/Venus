package dev.ilgax.venus.client.ui.page

import com.mojang.blaze3d.platform.InputConstants
import dev.ilgax.venus.client.ui.component.HoverSet
import dev.ilgax.venus.client.ui.component.VenusControls
import dev.ilgax.venus.client.ui.component.VenusEmptyState
import dev.ilgax.venus.client.ui.core.Bounds
import dev.ilgax.venus.client.ui.core.ModalKind
import dev.ilgax.venus.client.ui.core.ToastKind
import dev.ilgax.venus.client.ui.core.UiRuntime
import dev.ilgax.venus.client.ui.core.VenusDimensions
import dev.ilgax.venus.client.ui.core.VenusSpacing
import dev.ilgax.venus.client.ui.core.VenusTheme
import dev.ilgax.venus.client.ui.render.VenusDraw
import dev.ilgax.venus.client.ui.render.VenusIcons
import dev.ilgax.venus.client.ui.widget.VenusList
import dev.ilgax.venus.client.ui.widget.VenusTextField
import dev.ilgax.venus.client.ui.widget.scrollbarForList
import dev.ilgax.venus.protocol.FileEntryPacket
import dev.ilgax.venus.protocol.FileRootPacket
import dev.ilgax.venus.state.SessionState
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.MultiLineEditBox
import net.minecraft.network.chat.Component
import java.nio.file.Files
import java.nio.file.Path

class FilesPage(
    private val requestRoots: () -> String,
    private val requestList: (root: String, path: String, offset: Int, after: String?) -> String,
    private val action: (String, String, String, String?, Boolean) -> String,
    private val upload: (String, String, String, Boolean) -> String,
    private val download: (String, String, String, Boolean) -> String,
    private val openEditor: (String, String) -> String,
    private val saveEditor: (String, String, String, String, Boolean) -> String,
    private val cancelTransfer: (String) -> Unit,
    private val confirm: (String, String, () -> Unit, ModalKind) -> Unit,
    private val toast: (ToastKind, String, String) -> Unit,
    saveRoot: (String, String?, String, String, Boolean) -> String = { _, _, _, _, _ -> error("Root setup is unavailable") },
) : VenusPageContract {
    private var bounds = Bounds(0, 0, 0, 0)
    private val pathField = VenusTextField(UiRuntime.font(), width = 200, placeholder = "Server directory")
    private val destinationField = VenusTextField(UiRuntime.font(), width = 200, placeholder = "Server destination")
    private val localField = VenusTextField(UiRuntime.font(), width = 200, placeholder = "Local source / destination")
    private val editor =
        MultiLineEditBox
            .builder()
            .setPlaceholder(Component.literal("File contents"))
            .setShowBackground(true)
            .setShowDecorations(true)
            .build(UiRuntime.font(), 200, 120, Component.literal("File editor"))
            .apply {
                setCharacterLimit(1_048_576)
                setLineLimit(100_000)
                visible = false
            }
    private var list: VenusList? = null
    private var selectedRootId: String? = null
    private var currentPath = ""
    private var selectedPath: String? = null
    private var selectedKind: String? = null
    private var selectedEditable = false
    private var nextOffset: Int? = null
    private var nextAfter: String? = null

    // Where each page seen so far in this folder started, so Previous can go back. The last one is the current page.
    private val pageStarts = mutableListOf(PageStart(0, null))
    private var requestedRoots = false
    private var lastListRequest: String? = null
    private var lastActionRequest: String? = null
    private var pendingReplace: PendingReplace? = null
    private var handledActionRequest: String? = null
    private val refreshedUploads = mutableSetOf<String>()
    private var loadedEditorHash: String? = null
    private var buttonBounds: Map<String, Bounds> = emptyMap()
    private val hovers = HoverSet()
    private var setupOpen = false
    private val setup = FileRootsSetup(saveRoot, { requestRoots() }, confirm, toast) { setupOpen = false }

    internal fun currentUiState(): FilesUiState =
        FilesUiState(
            selectedRootId = selectedRootId,
            currentPath = currentPath,
            selectedPath = selectedPath,
            selectedKind = selectedKind,
            selectedEditable = selectedEditable,
            nextOffset = nextOffset,
            page = pageStarts.size,
            requestedRoots = requestedRoots,
            lastListRequest = lastListRequest,
            lastActionRequest = lastActionRequest,
            loadedEditorHash = loadedEditorHash,
        )

    init {
        pathField.editBox.setMaxLength(1024)
        destinationField.editBox.setMaxLength(1024)
        localField.editBox.setMaxLength(4096)
    }

    fun widgets(): List<AbstractWidget> = listOf(pathField.editBox, destinationField.editBox, localField.editBox) + setup.widgets() + editor

    override fun layout(contentBounds: Bounds) {
        bounds = contentBounds.inset(VenusDimensions.CONTENT_PADDING)
        val topY = bounds.y + 24
        pathField.layout(Bounds(bounds.x + 96, topY, bounds.width - 96 - 178, VenusDimensions.INPUT_HEIGHT))
        val listTop = topY + VenusDimensions.INPUT_HEIGHT + VenusSpacing.SM
        val listHeight = (bounds.height - 132).coerceAtLeast(60)
        list = VenusList(Bounds(bounds.x, listTop, bounds.width, listHeight))
        destinationField.layout(
            Bounds(bounds.x, listTop + listHeight + VenusSpacing.SM, bounds.width / 2 - 4, VenusDimensions.INPUT_HEIGHT),
        )
        localField.layout(
            Bounds(
                bounds.x + bounds.width / 2 + 4,
                listTop + listHeight + VenusSpacing.SM,
                bounds.width / 2 - 4,
                VenusDimensions.INPUT_HEIGHT,
            ),
        )
        editor.setX(bounds.x)
        editor.setY(bounds.y + 24)
        editor.setWidth(bounds.width)
        // Leave room under the editor for its character counter above the buttons.
        editor.setHeight((bounds.height - 68).coerceAtLeast(80))
        setup.layout(bounds)
    }

    override fun onEnter() {
        setFieldsVisible(true)
        if (SessionState.sessionActive && !requestedRoots) {
            requestRoots()
            requestedRoots = true
        }
    }

    override fun onLeave() {
        setFieldsVisible(false)
        setup.setVisible(false)
        editor.visible = false
    }

    override fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        if (!SessionState.sessionActive) {
            requestedRoots = false
        } else if (shouldRequestFileRoots(SessionState.sessionActive, requestedRoots)) {
            requestRoots()
            requestedRoots = true
        }
        setup.setVisible(false)
        resolveActionResult()
        refreshAfterUploads()
        val editState = SessionState.fileEditor
        if (editState != null) {
            renderEditor(g, font, mouseX, mouseY, editState)
            return
        }
        editor.visible = false
        setFieldsVisible(true)
        val titleW = VenusDraw.eyebrow(g, font, "Files", bounds.x, bounds.y + 2, VenusTheme.TEXT)
        if (!SessionState.sessionActive) {
            setFieldsVisible(false)
            VenusEmptyState(bounds)
                .apply {
                    icon = "access"
                    message = "Authenticate to manage files"
                    subtext = "File access opens once your session is active"
                }.render(g, font)
            return
        }
        val rootsPacket = SessionState.latestFileRoots
        // Setup lists every root, including ones whose folder is missing; browsing only uses the working ones.
        val allRoots = rootsPacket?.roots.orEmpty()
        val roots = allRoots.filter { it.available }
        val canManage = rootsPacket?.canManage == true
        if (canManage && (setupOpen || roots.isEmpty())) {
            setFieldsVisible(false)
            buttonBounds = emptyMap()
            setup.render(g, font, mouseX, mouseY, allRoots)
            return
        }
        setupOpen = false
        if (roots.isEmpty()) {
            setFieldsVisible(false)
            VenusEmptyState(bounds)
                .apply {
                    icon = "folder"
                    message = if (rootsPacket == null) "Loading file roots" else "File access is disabled"
                    subtext = if (rootsPacket == null) null else "Add a root under files.roots in the server's config.yml"
                }.render(g, font)
            return
        }
        renderBreadcrumb(g, font, bounds.x + titleW + 10, bounds.y + 2)
        ensureRoot(roots)
        pathField.renderBackground(g, mouseX, mouseY)
        destinationField.renderBackground(g, mouseX, mouseY)
        localField.renderBackground(g, mouseX, mouseY)
        val localPreview = resolvedLocalPreview(localField.value)
        if (localPreview.isNotEmpty()) {
            VenusDraw.text(
                g,
                font,
                font.plainSubstrByWidth("Local: $localPreview", bounds.width),
                bounds.x,
                localField.bounds.bottom + 2,
                VenusTheme.TEXT_DISABLED,
                false,
            )
        }
        val root = roots.first { it.id == selectedRootId }
        val rootBounds = Bounds(bounds.x, bounds.y + 24, 90, VenusDimensions.INPUT_HEIGHT)
        drawButton(g, font, rootBounds, root.label, mouseX, mouseY, icon = "folder")
        val rootsBounds = Bounds(bounds.right - 170, bounds.y + 24, 54, VenusDimensions.INPUT_HEIGHT)
        val refreshBounds = Bounds(bounds.right - 112, bounds.y + 24, 54, VenusDimensions.INPUT_HEIGHT)
        val upBounds = Bounds(bounds.right - 54, bounds.y + 24, 54, VenusDimensions.INPUT_HEIGHT)
        drawButton(g, font, rootsBounds, "Roots", mouseX, mouseY, enabled = canManage, ghost = true)
        drawButton(g, font, refreshBounds, "Refresh", mouseX, mouseY, ghost = true)
        drawButton(g, font, upBounds, "Up", mouseX, mouseY, ghost = true)

        val entries = currentEntries()
        val list = list ?: return
        list.render(g, mouseX, mouseY, entries.size, scrollbarForList(list) { entries.size }, "Directory is empty") { index, row, hovered ->
            val entry = entries[index]
            val selected = entry.path == selectedPath
            val rb = row.inset(0, 1)
            if (selected) {
                VenusDraw.roundRect(g, rb, VenusDraw.withAlpha(VenusTheme.ACTIVE, 0.8f))
                VenusDraw.roundRect(g, Bounds(rb.x + 1, rb.y + 4, 2, rb.height - 8), VenusTheme.ACCENT, 1)
            } else if (hovered) {
                VenusDraw.roundRect(g, rb, VenusTheme.HOVER)
            }
            val (icon, iconColor) =
                when (entry.kind) {
                    "directory" -> "folder" to VenusTheme.ACCENT
                    "symlink" -> "link" to VenusTheme.ACCENT_2
                    else -> "file" to VenusTheme.TEXT_MUTED
                }
            val textY = rb.y + (rb.height - font.lineHeight) / 2 + 1
            VenusIcons.draw(g, icon, rb.x + 8, rb.centerY - VenusIcons.SIZE / 2, iconColor)
            val size = if (entry.kind == "file") formatBytes(entry.sizeBytes) else ""
            VenusDraw.textTruncated(
                g,
                font,
                entry.name,
                rb.x + 22,
                textY,
                rb.width - 40 - font.width(size),
                if (entry.kind == "directory") VenusTheme.TEXT else VenusDraw.blendColor(VenusTheme.TEXT, VenusTheme.TEXT_MUTED, 0.15f),
                false,
            )
            VenusDraw.textRight(g, font, size, rb.right - 8, textY, VenusTheme.TEXT_DISABLED, false)
        }

        val y = bounds.bottom - 28
        // The last slot holds the two page buttons side by side.
        val labels = listOf("Open", "Upload", "Download", "New File", "New Folder", "Move", "Delete", "Page")
        val gap = 3
        val width = ((bounds.width - gap * (labels.size - 1)) / labels.size).coerceAtLeast(42)
        val buttons = linkedMapOf<String, Bounds>()
        labels.forEachIndexed { index, label ->
            val b = Bounds(bounds.x + index * (width + gap), y, width, 22)
            if (label == "Page") {
                val half = (width - gap) / 2
                val previous = Bounds(b.x, y, half, 22)
                val next = Bounds(b.right - half, y, half, 22)
                buttons["Previous"] = previous
                buttons["Next"] = next
                drawButton(g, font, previous, "<", mouseX, mouseY, pageStarts.size > 1)
                drawButton(g, font, next, ">", mouseX, mouseY, nextOffset != null)
                return@forEachIndexed
            }
            buttons[label] = b
            drawButton(
                g,
                font,
                b,
                label,
                mouseX,
                mouseY,
                true,
                label == "Delete",
                primary =
                    label == "Open",
            )
        }
        buttonBounds = buttons + mapOf("Root" to rootBounds, "Roots" to rootsBounds, "Refresh" to refreshBounds, "Up" to upBounds)
        renderTransfer(g, font)
    }

    private fun renderEditor(
        g: GuiGraphicsExtractor,
        font: Font,
        mouseX: Int,
        mouseY: Int,
        state: dev.ilgax.venus.state.FileEditorState,
    ) {
        setFieldsVisible(false)
        editor.visible = true
        if (loadedEditorHash != state.sha256) {
            editor.setValue(state.content)
            loadedEditorHash = state.sha256
        }
        val w = VenusDraw.eyebrow(g, font, "Editing", bounds.x, bounds.y + 2, VenusTheme.ACCENT)
        VenusDraw.textTruncated(g, font, state.path, bounds.x + w + 8, bounds.y + 2, bounds.width - w - 8, VenusTheme.TEXT, false)
        VenusDraw.roundOutline(
            g,
            editor.x - 2,
            editor.y - 2,
            editor.width + 4,
            editor.height + 4,
            VenusDraw.withAlpha(VenusTheme.ACCENT, if (editor.isFocused) 0.45f else 0.12f),
            VenusTheme.RADIUS + 2,
        )
        val save = Bounds(bounds.right - 162, bounds.bottom - 26, 76, 22)
        val force = Bounds(bounds.right - 82, bounds.bottom - 26, 78, 22)
        val close = Bounds(bounds.x, bounds.bottom - 26, 64, 22)
        drawButton(g, font, close, "Close", mouseX, mouseY, ghost = true)
        drawButton(g, font, save, "Save", mouseX, mouseY, primary = true)
        drawButton(g, font, force, "Force Save", mouseX, mouseY, danger = true)
        buttonBounds = mapOf("EditorClose" to close, "EditorSave" to save, "EditorForce" to force)
    }

    override fun mouseClicked(
        mouseX: Double,
        mouseY: Double,
        button: Int,
    ): Boolean {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false
        val x = mouseX.toInt()
        val y = mouseY.toInt()
        if (setupVisible()) return setup.mouseClicked(x, y, SessionState.latestFileRoots?.roots.orEmpty())
        buttonBounds.entries.firstOrNull { it.value.contains(x, y) }?.let {
            handleButton(it.key)
            return true
        }
        val entries = currentEntries()
        val index = list?.hitTest(x, y, entries.size) ?: -1
        if (index >= 0) {
            val entry = entries[index]
            selectedPath = entry.path
            selectedKind = entry.kind
            selectedEditable = entry.editable
            // The selected item's folder, so Upload goes next to it rather than over it; type a name to rename on Move.
            destinationField.setValue(entry.path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" })
            return true
        }
        return false
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        if (setupVisible()) {
            return setup.mouseScrolled(
                mouseX.toInt(),
                mouseY.toInt(),
                scrollY,
                SessionState.latestFileRoots
                    ?.roots
                    .orEmpty()
                    .size,
            )
        }
        val entries = currentEntries()
        val list = list ?: return false
        if (!list.bounds.contains(mouseX.toInt(), mouseY.toInt())) return false
        list.scroll(if (scrollY > 0) -1 else 1, entries.size)
        return true
    }

    private fun handleButton(name: String) {
        // Editor buttons carry their own root, and a page rebuilt while the editor
        // is open (e.g. the panel reopened after respawning) has no root selected yet.
        when (name) {
            "EditorClose" -> {
                SessionState.closeFileEditor()
                loadedEditorHash = null
                return
            }
            "EditorSave" -> return saveCurrentEditor(force = false)
            "EditorForce" ->
                return confirm("Force save", "Overwrite the server file even if it changed?", {
                    saveCurrentEditor(force = true)
                }, ModalKind.DANGER)
        }
        val root = selectedRootId ?: return
        when (name) {
            "Root" -> cycleRoot()
            "Roots" ->
                if (SessionState.latestFileRoots?.canManage == true) {
                    setupOpen = true
                } else {
                    toast(ToastKind.WARN, "Root setup is off", "This server only allows file roots set in its config.yml.")
                }
            "Refresh" -> navigate(pathField.value)
            "Up" -> navigate(currentPath.substringBeforeLast('/', ""))
            "Open" -> {
                val path = selectedPath ?: return
                if (selectedKind == "directory") {
                    navigate(path)
                } else if (selectedEditable) {
                    runRequest { openEditor(root, path) }
                } else {
                    toast(ToastKind.WARN, "Cannot edit file", "Only UTF-8 files up to 1 MiB can be opened in the editor.")
                }
            }
            "Upload" -> {
                val local = localField.value.trim()
                val name = runCatching { Path.of(local).fileName?.toString() }.getOrNull()
                if (local.isEmpty() || name.isNullOrBlank()) {
                    toast(ToastKind.WARN, "Choose a local file", "Type the path of the file to upload in the local field.")
                    return
                }
                val destination = destinationFor(name)
                sendReplaceable(destination) { overwrite -> upload(local, root, destination, overwrite) }
            }
            "Download" -> {
                val path = selectedPath ?: return
                val overwrite = localTargetExists(localField.value)
                if (overwrite) {
                    confirm("Replace local file", "The selected local destination exists. Replace it?", {
                        runRequest { download(root, path, localField.value, true) }
                    }, ModalKind.WARN)
                } else {
                    runRequest { download(root, path, localField.value, false) }
                }
            }
            "New File" -> runAction("create_file", destinationField.value)
            "New Folder" -> runAction("create_directory", destinationField.value)
            "Move" -> {
                val source = selectedPath ?: return
                val destination = destinationFor(source.substringAfterLast('/'))
                if (destination == source) {
                    toast(ToastKind.WARN, "Pick a destination", "Type a new name or folder to move it to.")
                    return
                }
                sendReplaceable(destination) { overwrite -> action(root, "move", source, destination, overwrite) }
            }
            "Delete" -> {
                val path = selectedPath ?: return
                confirm("Delete file", "Permanently delete $path? Directories are deleted recursively.", {
                    runRequest { action(root, "delete", path, null, false) }
                }, ModalKind.DANGER)
            }
            "Next" ->
                nextOffset?.let {
                    pageStarts += PageStart(it, nextAfter)
                    requestPage(root)
                }
            "Previous" ->
                if (pageStarts.size > 1) {
                    pageStarts.removeLast()
                    requestPage(root)
                }
            "CancelTransfer" ->
                SessionState.activeFileTransfers.lastOrNull { it.status == "running" }?.let {
                    cancelTransfer(
                        it.transferId,
                    )
                }
        }
    }

    /**
     * The server path the destination field points at for an item called [name]: the field itself, or [name]
     * inside it when it names a folder (ends with `/`, is empty for the current folder, or is a listed folder).
     */
    private fun destinationFor(name: String): String {
        val typed = destinationField.value.trim().replace('\\', '/')
        val folder =
            when {
                typed.isEmpty() -> currentPath
                typed.endsWith('/') -> typed.trimEnd('/')
                currentEntries().any { it.path == typed && it.kind == "directory" } -> typed
                else -> return typed
            }
        return if (folder.isEmpty()) name else "$folder/$name"
    }

    /**
     * Sends a request without replacing anything. If the server says [path] already exists, a confirm naming it
     * offers to send it again with replace on, so nothing is replaced without asking.
     */
    private fun sendReplaceable(
        path: String,
        send: (overwrite: Boolean) -> String,
    ) {
        runCatching { send(false) }
            .onSuccess {
                lastActionRequest = it
                pendingReplace = PendingReplace(it, path) { send(true) }
            }.onFailure { toast(ToastKind.DANGER, "File request failed", it.message ?: "Invalid path") }
    }

    private fun saveCurrentEditor(force: Boolean) {
        val state = SessionState.fileEditor ?: return
        runRequest { saveEditor(state.rootId, state.path, editor.value, state.sha256, force) }
    }

    private fun runAction(
        actionName: String,
        path: String,
    ) {
        val root = selectedRootId ?: return
        runRequest { action(root, actionName, path, null, false).also { lastActionRequest = it } }
    }

    private fun runRequest(block: () -> String) {
        runCatching(block)
            .onSuccess { lastActionRequest = it }
            .onFailure { toast(ToastKind.DANGER, "File request failed", it.message ?: "Invalid path") }
    }

    private fun ensureRoot(roots: List<FileRootPacket>) {
        if (selectedRootId !in roots.map { it.id }) {
            selectedRootId = roots.first().id
            navigate("")
        }
    }

    private fun cycleRoot() {
        val roots =
            SessionState.latestFileRoots
                ?.roots
                .orEmpty()
                .filter { it.available }
        if (roots.isEmpty()) return
        val index = roots.indexOfFirst { it.id == selectedRootId }.coerceAtLeast(0)
        selectedRootId = roots[(index + 1) % roots.size].id
        navigate("")
    }

    /** Lists [path] from its first page, or reloads the current page when [keepPage] (after a change in this folder). */
    private fun navigate(
        path: String,
        keepPage: Boolean = false,
    ) {
        val root = selectedRootId ?: return
        currentPath = path.replace('\\', '/').trim('/')
        pathField.setValue(currentPath)
        if (!keepPage) {
            pageStarts.clear()
            pageStarts += PageStart(0, null)
        }
        requestPage(root)
    }

    private fun requestPage(root: String) {
        val start = pageStarts.last()
        selectedPath = null
        selectedKind = null
        selectedEditable = false
        nextOffset = null
        nextAfter = null
        lastListRequest = requestList(root, currentPath, start.offset, start.after)
        lastActionRequest = lastListRequest
    }

    private fun currentEntries(): List<FileEntryPacket> {
        val packet = SessionState.latestFileList ?: return emptyList()
        if (!isCurrentFileList(packet, selectedRootId, currentPath, lastListRequest)) return emptyList()
        nextOffset = packet.nextOffset
        nextAfter = packet.nextAfter
        return packet.entries
    }

    private fun resolveActionResult() {
        val result = SessionState.latestFileActionResult ?: return
        if (result.requestId != lastActionRequest || result.requestId == handledActionRequest) return
        handledActionRequest = result.requestId
        val replace = pendingReplace?.takeIf { it.requestId == result.requestId }
        pendingReplace = null
        if (!result.success && result.code == "already_exists" && replace != null) {
            confirm("Replace file", "${replace.path} already exists on the server. Replace it?", {
                runRequest(replace.retry)
            }, ModalKind.WARN)
            return
        }
        toast(
            if (result.success) ToastKind.SUCCESS else ToastKind.DANGER,
            if (result.success) "File action complete" else "File action failed",
            result.message,
        )
        if (result.success) navigate(currentPath, keepPage = true)
    }

    // An upload (including an editor save) changes the listing, e.g. the file size, so
    // reload it once each upload finishes.
    private fun refreshAfterUploads() {
        val finished =
            SessionState.activeFileTransfers
                .filter { it.direction == "upload" && it.status == "completed" && it.transferId !in refreshedUploads }
        if (finished.isEmpty()) return
        finished.forEach { refreshedUploads += it.transferId }
        if (SessionState.fileEditor == null) navigate(currentPath, keepPage = true)
    }

    private fun setupVisible(): Boolean {
        val packet = SessionState.latestFileRoots ?: return false
        val wanted = setupOpen || packet.roots.none { it.available }
        return SessionState.sessionActive && SessionState.fileEditor == null && packet.canManage && wanted
    }

    private fun setFieldsVisible(visible: Boolean) {
        pathField.setVisible(visible)
        destinationField.setVisible(visible)
        localField.setVisible(visible)
    }

    private fun renderBreadcrumb(
        g: GuiGraphicsExtractor,
        font: Font,
        x: Int,
        y: Int,
    ) {
        val parts = currentPath.split('/').filter { it.isNotEmpty() }
        val root =
            SessionState.latestFileRoots
                ?.roots
                ?.firstOrNull { it.id == selectedRootId }
                ?.label ?: return
        var cx = x
        val limit = bounds.right - 200
        (listOf(root) + parts).forEachIndexed { i, part ->
            if (cx > limit) return
            if (i > 0) {
                VenusDraw.text(g, font, "/", cx, y, VenusTheme.TEXT_DISABLED, false)
                cx += font.width("/") + 4
            }
            val last = i == parts.size
            val shown =
                VenusDraw.textTruncated(
                    g,
                    font,
                    part,
                    cx,
                    y,
                    limit - cx,
                    if (last) VenusTheme.TEXT_MUTED else VenusTheme.TEXT_DISABLED,
                    false,
                )
            cx += font.width(shown) + 4
        }
    }

    private fun renderTransfer(
        g: GuiGraphicsExtractor,
        font: Font,
    ) {
        val transfer = SessionState.activeFileTransfers.lastOrNull() ?: return
        val text =
            "${transfer.direction}: ${formatBytes(transfer.transferredBytes)} / ${formatBytes(transfer.totalBytes)} " +
                "${formatBytes(transfer.bytesPerSecond)}/s ${transfer.status}"
        VenusDraw.textRight(g, font, text, bounds.right, bounds.y, VenusTheme.TEXT_MUTED, false)
        if (transfer.totalBytes > 0) {
            val w = font.width(text).coerceAtMost(bounds.width / 2)
            VenusDraw.gradientProgress(
                g,
                Bounds(bounds.right - w, bounds.y + font.lineHeight + 1, w, 2),
                transfer.transferredBytes.toFloat() / transfer.totalBytes,
            )
        }
        if (transfer.status == "running") {
            val cancel = Bounds(bounds.right - 48, bounds.y + 12, 48, 18)
            drawButton(g, font, cancel, "Cancel", -1, -1, danger = true)
            buttonBounds = buttonBounds + ("CancelTransfer" to cancel)
        }
    }

    private fun drawButton(
        g: GuiGraphicsExtractor,
        font: Font,
        button: Bounds,
        label: String,
        mouseX: Int,
        mouseY: Int,
        enabled: Boolean = true,
        danger: Boolean = false,
        primary: Boolean = false,
        ghost: Boolean = false,
        icon: String? = null,
    ) {
        val style =
            when {
                danger -> VenusControls.Style.DANGER
                primary -> VenusControls.Style.PRIMARY
                ghost -> VenusControls.Style.GHOST
                else -> VenusControls.Style.SECONDARY
            }
        val shownIcon = icon?.takeIf { font.width(label) + VenusIcons.SIZE + 11 <= button.width }
        VenusControls.button(g, font, button, label, hovers.value(label, button.contains(mouseX, mouseY)), style, enabled, shownIcon)
    }

    private fun localTargetExists(raw: String): Boolean =
        runCatching {
            val path = Path.of(raw)
            val resolved =
                if (path.isAbsolute) {
                    path
                } else {
                    UiRuntime.gameDirectory().resolve(path)
                }
            Files.exists(resolved.toAbsolutePath().normalize())
        }.getOrDefault(false)

    private fun resolvedLocalPreview(raw: String): String =
        runCatching {
            if (raw.isBlank()) return@runCatching ""
            val path = Path.of(raw)
            (
                if (path.isAbsolute) {
                    path
                } else {
                    UiRuntime.gameDirectory().resolve(path)
                }
            ).toAbsolutePath()
                .normalize()
                .toString()
        }.getOrDefault("")

    private fun formatBytes(bytes: Long): String =
        when {
            bytes >= 1_073_741_824 -> String.format("%.1f GiB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576 -> String.format("%.1f MiB", bytes / 1_048_576.0)
            bytes >= 1024 -> String.format("%.1f KiB", bytes / 1024.0)
            else -> "$bytes B"
        }
}

internal data class FilesUiState(
    val selectedRootId: String?,
    val currentPath: String,
    val selectedPath: String?,
    val selectedKind: String?,
    val selectedEditable: Boolean,
    val nextOffset: Int?,
    val page: Int,
    val requestedRoots: Boolean,
    val lastListRequest: String?,
    val lastActionRequest: String?,
    val loadedEditorHash: String?,
)

/** A request that is resent with replace on if the server says [path] already exists. */
private class PendingReplace(
    val requestId: String,
    val path: String,
    val retry: () -> String,
)

/** Where a page of a folder listing starts: [after] from newer servers, else the [offset] older ones use. */
private data class PageStart(
    val offset: Int,
    val after: String?,
)

internal fun isCurrentFileList(
    packet: dev.ilgax.venus.protocol.FileListPacket,
    rootId: String?,
    path: String,
    requestId: String?,
): Boolean = packet.rootId == rootId && packet.path == path && packet.requestId == requestId

internal fun shouldRequestFileRoots(
    sessionActive: Boolean,
    requestedRoots: Boolean,
): Boolean = sessionActive && !requestedRoots
