package com.example.freezer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private enum class FilterTab {
        ALL,
        FREEZE_LIST,
        FROZEN
    }

    private lateinit var freezeManager: AppFreezeManager
    private lateinit var adapter: AppAdapter

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var rootCoordinator: View
    private lateinit var txtOwnerStatus: TextView
    private lateinit var btnSelectMode: MaterialButton

    private lateinit var layoutSetup: ScrollView
    private lateinit var txtAdbCommand: TextView
    private lateinit var btnCopyCommand: MaterialButton
    private lateinit var btnVerifyOwner: MaterialButton

    private lateinit var layoutMain: LinearLayout
    private lateinit var txtFrozenSummary: TextView
    private lateinit var btnRemoveOwner: MaterialButton
    private lateinit var edtSearch: EditText
    private lateinit var btnClearSearch: ImageButton
    private lateinit var tabAllApps: MaterialButton
    private lateinit var tabFreezeList: MaterialButton
    private lateinit var tabFrozen: MaterialButton
    private lateinit var btnFreezeAll: MaterialButton
    private lateinit var btnUnfreezeAll: MaterialButton
    private lateinit var progressBar: LinearProgressIndicator
    private lateinit var recyclerApps: RecyclerView
    private lateinit var txtEmptyState: TextView

    private lateinit var layoutSelectionBar: LinearLayout
    private lateinit var txtSelectedCount: TextView
    private lateinit var btnRemoveFromList: MaterialButton
    private lateinit var btnAddToList: MaterialButton

    private var allApps: List<AppEntry> = emptyList()
    private var currentTab = FilterTab.ALL
    private var searchQuery = ""
    private var isSelectionMode = false
    private val selectedPackages = LinkedHashSet<String>()
    private var isBusy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        freezeManager = AppFreezeManager(applicationContext)
        bindViews()
        setupRecycler()
        setupListeners()
        refreshOwnerAndApps()
    }

    override fun onResume() {
        super.onResume()
        refreshOwnerAndApps()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    private fun bindViews() {
        rootCoordinator = findViewById(R.id.rootCoordinator)
        txtOwnerStatus = findViewById(R.id.txtOwnerStatus)
        btnSelectMode = findViewById(R.id.btnSelectMode)

        layoutSetup = findViewById(R.id.layoutSetup)
        txtAdbCommand = findViewById(R.id.txtAdbCommand)
        btnCopyCommand = findViewById(R.id.btnCopyCommand)
        btnVerifyOwner = findViewById(R.id.btnVerifyOwner)

        layoutMain = findViewById(R.id.layoutMain)
        txtFrozenSummary = findViewById(R.id.txtFrozenSummary)
        btnRemoveOwner = findViewById(R.id.btnRemoveOwner)
        edtSearch = findViewById(R.id.edtSearch)
        btnClearSearch = findViewById(R.id.btnClearSearch)
        tabAllApps = findViewById(R.id.tabAllApps)
        tabFreezeList = findViewById(R.id.tabFreezeList)
        tabFrozen = findViewById(R.id.tabFrozen)
        btnFreezeAll = findViewById(R.id.btnFreezeAll)
        btnUnfreezeAll = findViewById(R.id.btnUnfreezeAll)
        progressBar = findViewById(R.id.progressBar)
        recyclerApps = findViewById(R.id.recyclerApps)
        txtEmptyState = findViewById(R.id.txtEmptyState)

        layoutSelectionBar = findViewById(R.id.layoutSelectionBar)
        txtSelectedCount = findViewById(R.id.txtSelectedCount)
        btnRemoveFromList = findViewById(R.id.btnRemoveFromList)
        btnAddToList = findViewById(R.id.btnAddToList)
    }

    private fun setupRecycler() {
        adapter = AppAdapter(
            onItemClick = { entry ->
                if (isSelectionMode) {
                    toggleSelection(entry.packageName)
                } else if (!isBusy) {
                    toggleFreezeApp(entry)
                }
            },
            onItemLongClick = { entry ->
                if (!isBusy) {
                    if (!isSelectionMode) {
                        enterSelectionMode(entry.packageName)
                    } else {
                        toggleSelection(entry.packageName)
                    }
                }
            }
        )
        recyclerApps.layoutManager = LinearLayoutManager(this)
        recyclerApps.adapter = adapter
    }

    private fun setupListeners() {
        btnCopyCommand.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText(
                "Device Owner Command",
                getString(R.string.setup_adb_command)
            )
            clipboard.setPrimaryClip(clip)
            showMessage(getString(R.string.msg_command_copied))
        }

        btnVerifyOwner.setOnClickListener {
            if (freezeManager.isDeviceOwner()) {
                showMessage(getString(R.string.msg_owner_activated))
                refreshOwnerAndApps()
            } else {
                showMessage(getString(R.string.msg_owner_not_yet))
            }
        }

        btnSelectMode.setOnClickListener {
            if (isSelectionMode) {
                exitSelectionMode()
            } else {
                enterSelectionMode(null)
            }
        }

        edtSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim().orEmpty()
                btnClearSearch.visibility = if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
                renderFilteredList()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        btnClearSearch.setOnClickListener {
            edtSearch.setText("")
        }

        tabAllApps.setOnClickListener {
            currentTab = FilterTab.ALL
            updateTabStyles()
            renderFilteredList()
        }

        tabFreezeList.setOnClickListener {
            currentTab = FilterTab.FREEZE_LIST
            updateTabStyles()
            renderFilteredList()
        }

        tabFrozen.setOnClickListener {
            currentTab = FilterTab.FROZEN
            updateTabStyles()
            renderFilteredList()
        }

        btnFreezeAll.setOnClickListener {
            if (!isBusy) {
                runFreezeAll()
            }
        }

        btnUnfreezeAll.setOnClickListener {
            if (!isBusy) {
                runUnfreezeAll()
            }
        }

        btnAddToList.setOnClickListener {
            addSelectedToFreezeList()
        }

        btnRemoveFromList.setOnClickListener {
            removeSelectedFromFreezeList()
        }

        btnRemoveOwner.setOnClickListener {
            if (!isBusy) {
                confirmRemoveOwnerRights()
            }
        }
    }

    private fun refreshOwnerAndApps() {
        val isOwner = freezeManager.isDeviceOwner()
        if (!isOwner) {
            isSelectionMode = false
            selectedPackages.clear()
            layoutSetup.visibility = View.VISIBLE
            layoutMain.visibility = View.GONE
            btnSelectMode.visibility = View.GONE
            txtOwnerStatus.text = getString(R.string.status_owner_inactive)
            txtOwnerStatus.setTextColor(ContextCompat.getColor(this, R.color.warning_amber))
            return
        }

        layoutSetup.visibility = View.GONE
        layoutMain.visibility = View.VISIBLE
        btnSelectMode.visibility = View.VISIBLE
        txtOwnerStatus.text = getString(R.string.status_owner_active)
        txtOwnerStatus.setTextColor(ContextCompat.getColor(this, R.color.ice_blue))

        reloadAppsAsync()
    }

    private fun reloadAppsAsync(onComplete: (() -> Unit)? = null) {
        setBusy(true)
        executor.execute {
            val loaded = freezeManager.loadApps()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                allApps = loaded
                setBusy(false)
                updateCountsAndTabs()
                renderFilteredList()
                onComplete?.invoke()
            }
        }
    }

    private fun toggleFreezeApp(entry: AppEntry) {
        val targetFreeze = !entry.isFrozen
        setBusy(true)
        executor.execute {
            val result = freezeManager.setAppFrozen(entry.packageName, entry.label, targetFreeze)
            val refreshed = freezeManager.loadApps()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                allApps = refreshed
                setBusy(false)
                updateCountsAndTabs()
                renderFilteredList()
                when (result) {
                    is FreezeActionResult.Success -> {
                        val msg = if (result.isNowFrozen) {
                            getString(R.string.msg_froze_app, result.label)
                        } else {
                            getString(R.string.msg_unfroze_app, result.label)
                        }
                        showMessage(msg)
                    }
                    is FreezeActionResult.Error -> {
                        showErrorDialog(result.message)
                    }
                }
            }
        }
    }

    private fun runFreezeAll() {
        val freezeList = freezeManager.storage.getFreezeList()
        if (freezeList.isEmpty()) {
            showMessage(getString(R.string.msg_freeze_all_empty))
            return
        }
        setBusy(true)
        executor.execute {
            val batch = freezeManager.freezeAllInList()
            val refreshed = freezeManager.loadApps()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                allApps = refreshed
                setBusy(false)
                updateCountsAndTabs()
                renderFilteredList()
                if (batch.failedMessages.isEmpty()) {
                    showMessage(getString(R.string.msg_freeze_all_done, batch.succeededCount))
                } else {
                    showMessage(
                        getString(
                            R.string.msg_freeze_all_partial,
                            batch.succeededCount,
                            batch.failedMessages.size
                        )
                    )
                    showErrorDialog(batch.failedMessages.joinToString("\n"))
                }
            }
        }
    }

    private fun runUnfreezeAll() {
        setBusy(true)
        executor.execute {
            val batch = freezeManager.unfreezeAll()
            val refreshed = freezeManager.loadApps()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                allApps = refreshed
                setBusy(false)
                updateCountsAndTabs()
                renderFilteredList()
                if (batch.succeededCount == 0 && batch.failedMessages.isEmpty()) {
                    showMessage(getString(R.string.msg_unfreeze_all_empty))
                } else if (batch.failedMessages.isEmpty()) {
                    showMessage(getString(R.string.msg_unfreeze_all_done, batch.succeededCount))
                } else {
                    showMessage(
                        getString(
                            R.string.msg_unfreeze_all_partial,
                            batch.succeededCount,
                            batch.failedMessages.size
                        )
                    )
                    showErrorDialog(batch.failedMessages.joinToString("\n"))
                }
            }
        }
    }

    private fun confirmRemoveOwnerRights() {
        MaterialAlertDialogBuilder(this, R.style.Theme_AppFreezer_Dialog)
            .setTitle(R.string.dialog_remove_owner_title)
            .setMessage(R.string.dialog_remove_owner_message)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.dialog_remove_owner_confirm) { _, _ ->
                executeRemoveOwnerRights()
            }
            .show()
    }

    private fun executeRemoveOwnerRights() {
        setBusy(true)
        executor.execute {
            val result = freezeManager.removeOwnerRights()
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                setBusy(false)
                when (result) {
                    is RemoveOwnerResult.Success -> {
                        allApps = emptyList()
                        showMessage(getString(R.string.msg_owner_removed))
                        refreshOwnerAndApps()
                    }
                    is RemoveOwnerResult.Error -> {
                        reloadAppsAsync {
                            showErrorDialog(result.message)
                        }
                    }
                }
            }
        }
    }

    private fun enterSelectionMode(initialPackage: String?) {
        isSelectionMode = true
        selectedPackages.clear()
        if (initialPackage != null) {
            selectedPackages.add(initialPackage)
        }
        btnSelectMode.text = getString(R.string.btn_cancel)
        layoutSelectionBar.visibility = View.VISIBLE
        updateSelectionBar()
        renderFilteredList()
    }

    private fun exitSelectionMode() {
        isSelectionMode = false
        selectedPackages.clear()
        btnSelectMode.text = getString(R.string.btn_select)
        layoutSelectionBar.visibility = View.GONE
        renderFilteredList()
    }

    private fun toggleSelection(packageName: String) {
        if (selectedPackages.contains(packageName)) {
            selectedPackages.remove(packageName)
        } else {
            selectedPackages.add(packageName)
        }
        updateSelectionBar()
        renderFilteredList()
    }

    private fun updateSelectionBar() {
        val count = selectedPackages.size
        txtSelectedCount.text = getString(R.string.selected_count, count)
        btnAddToList.isEnabled = count > 0
        val hasAnyInList = allApps.any { it.packageName in selectedPackages && it.isInFreezeList }
        btnRemoveFromList.visibility = if (hasAnyInList || currentTab == FilterTab.FREEZE_LIST) {
            View.VISIBLE
        } else {
            View.GONE
        }
        btnRemoveFromList.isEnabled = count > 0 && hasAnyInList
    }

    private fun addSelectedToFreezeList() {
        if (selectedPackages.isEmpty()) return
        val toAdd = LinkedHashMap<String, String>()
        for (app in allApps) {
            if (app.packageName in selectedPackages) {
                toAdd[app.packageName] = app.label
            }
        }
        freezeManager.storage.addToFreezeList(toAdd)
        val count = toAdd.size
        exitSelectionMode()
        reloadAppsAsync {
            showMessage(getString(R.string.msg_added_to_list, count))
        }
    }

    private fun removeSelectedFromFreezeList() {
        if (selectedPackages.isEmpty()) return
        val toRemove = selectedPackages.toList()
        freezeManager.storage.removeFromFreezeList(toRemove)
        val count = toRemove.size
        exitSelectionMode()
        reloadAppsAsync {
            showMessage(getString(R.string.msg_removed_from_list, count))
        }
    }

    private fun updateCountsAndTabs() {
        val frozenCount = allApps.count { it.isFrozen }
        val freezeListCount = allApps.count { it.isInFreezeList }
        txtFrozenSummary.text = getString(R.string.status_frozen_count, frozenCount)
        tabFreezeList.text = getString(R.string.tab_freeze_list, freezeListCount)
        tabFrozen.text = getString(R.string.tab_frozen, frozenCount)
        updateTabStyles()
    }

    private fun updateTabStyles() {
        styleTab(tabAllApps, currentTab == FilterTab.ALL)
        styleTab(tabFreezeList, currentTab == FilterTab.FREEZE_LIST)
        styleTab(tabFrozen, currentTab == FilterTab.FROZEN)
    }

    private fun styleTab(button: MaterialButton, active: Boolean) {
        val iceBlue = ContextCompat.getColor(this, R.color.ice_blue)
        val iceTint = ContextCompat.getColor(this, R.color.ice_blue_tint)
        val iceBorder = ContextCompat.getColor(this, R.color.ice_blue_border)
        val surface = ContextCompat.getColor(this, R.color.bg_surface)
        val borderSubtle = ContextCompat.getColor(this, R.color.border_subtle)
        val textSecondary = ContextCompat.getColor(this, R.color.text_secondary)

        if (active) {
            button.backgroundTintList = ColorStateList.valueOf(iceTint)
            button.strokeColor = ColorStateList.valueOf(iceBorder)
            button.setTextColor(iceBlue)
        } else {
            button.backgroundTintList = ColorStateList.valueOf(surface)
            button.strokeColor = ColorStateList.valueOf(borderSubtle)
            button.setTextColor(textSecondary)
        }
    }

    private fun renderFilteredList() {
        val query = searchQuery.lowercase()
        val filtered = allApps.filter { app ->
            val matchesTab = when (currentTab) {
                FilterTab.ALL -> true
                FilterTab.FREEZE_LIST -> app.isInFreezeList
                FilterTab.FROZEN -> app.isFrozen
            }
            val matchesSearch = query.isEmpty() ||
                app.label.lowercase().contains(query) ||
                app.packageName.lowercase().contains(query)
            matchesTab && matchesSearch
        }

        val uiItems = filtered.map { app ->
            AppUiItem(
                entry = app,
                isSelected = app.packageName in selectedPackages,
                isSelectionMode = isSelectionMode
            )
        }
        adapter.submitList(uiItems)

        if (uiItems.isEmpty()) {
            txtEmptyState.visibility = View.VISIBLE
            txtEmptyState.text = when (currentTab) {
                FilterTab.FREEZE_LIST -> if (query.isEmpty()) {
                    getString(R.string.empty_freeze_list)
                } else {
                    getString(R.string.empty_apps)
                }
                FilterTab.FROZEN -> if (query.isEmpty()) {
                    getString(R.string.empty_frozen)
                } else {
                    getString(R.string.empty_apps)
                }
                FilterTab.ALL -> getString(R.string.empty_apps)
            }
        } else {
            txtEmptyState.visibility = View.GONE
        }
    }

    private fun setBusy(busy: Boolean) {
        isBusy = busy
        progressBar.visibility = if (busy) View.VISIBLE else View.GONE
        btnFreezeAll.isEnabled = !busy
        btnUnfreezeAll.isEnabled = !busy
        btnRemoveOwner.isEnabled = !busy
    }

    private fun showMessage(message: String) {
        Snackbar.make(rootCoordinator, message, Snackbar.LENGTH_SHORT)
            .setBackgroundTint(ContextCompat.getColor(this, R.color.bg_surface_elevated))
            .setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            .show()
    }

    private fun showErrorDialog(message: String) {
        MaterialAlertDialogBuilder(this, R.style.Theme_AppFreezer_Dialog)
            .setTitle(R.string.dialog_error_title)
            .setMessage(message)
            .setPositiveButton(R.string.dialog_ok, null)
            .show()
    }
}
