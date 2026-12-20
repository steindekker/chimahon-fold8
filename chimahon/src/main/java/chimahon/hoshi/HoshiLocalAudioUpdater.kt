package chimahon.hoshi

import android.content.Context
import android.util.Log
import chimahon.audio.WordAudioPreferences
import chimahon.audio.WordAudioService
import hoshi.card.setup.InstalledAudioIdentity
import hoshi.card.setup.SetupAsset
import hoshi.card.setup.SetupAudioUpdateStatus
import hoshi.card.setup.SetupFailure
import hoshi.card.setup.SetupManifest
import hoshi.card.setup.checkSetupAudioUpdate
import hoshi.card.setup.downloadSetupAudioToStaging
import hoshi.card.setup.replaceFileAtomically
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** UI/progress state of [HoshiLocalAudioUpdater]. */
sealed interface HoshiAudioUpdateState {
    data object Idle : HoshiAudioUpdateState
    data object Checking : HoshiAudioUpdateState
    data object SharedFromHoshiReader : HoshiAudioUpdateState
    data object NotInCatalog : HoshiAudioUpdateState
    data class UpToDate(val asset: SetupAsset) : HoshiAudioUpdateState
    data class UpdateAvailable(
        val asset: SetupAsset,
        val isFirstInstall: Boolean,
        val installedVersionUnknown: Boolean,
    ) : HoshiAudioUpdateState
    data class Downloading(val percent: Int, val installing: Boolean = false) : HoshiAudioUpdateState
    data object Updated : HoshiAudioUpdateState
    data class Failed(val message: String) : HoshiAudioUpdateState

    val isBusy: Boolean
        get() = this is Checking || this is Downloading
}

/**
 * Checks `setup.json` for offline local audio (`android.db`) updates and atomically downloads /
 * replaces Chimahon's standalone copy without corrupting any existing database on failure.
 *
 * When Chimahon is using Hoshi Reader's shared database via `HoshiSharedData`, this updater
 * refuses to silently download a duplicate 6 GB copy unless explicitly overridden.
 */
class HoshiLocalAudioUpdater internal constructor(
    private val audioDir: File,
    private val catalogUrl: () -> String,
    private val isCatalogAvailable: () -> Boolean,
    private val fetchManifest: () -> SetupManifest,
    private val openConnection: (URL) -> HttpURLConnection,
    private val readInstalledIdentity: () -> InstalledAudioIdentity?,
    private val isUsingSharedAudio: () -> Boolean,
    private val onInstalled: (targetFile: File, asset: SetupAsset) -> Unit,
    private val validateStagingFile: ((File) -> Boolean)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _state = MutableStateFlow<HoshiAudioUpdateState>(HoshiAudioUpdateState.Idle)
    val state: StateFlow<HoshiAudioUpdateState> = _state.asStateFlow()

    val isAvailable: Boolean
        get() = isCatalogAvailable()

    fun startCheckForUpdate(allowWhenShared: Boolean = false) {
        if (_state.value.isBusy) return
        scope.launch { checkForUpdate(allowWhenShared = allowWhenShared) }
    }

    fun startInstallOrUpdate(asset: SetupAsset? = null, allowWhenShared: Boolean = false) {
        if (_state.value.isBusy) return
        val targetAsset = asset ?: (_state.value as? HoshiAudioUpdateState.UpdateAvailable)?.asset
        scope.launch { installOrUpdate(asset = targetAsset, allowWhenShared = allowWhenShared) }
    }

    suspend fun checkForUpdate(allowWhenShared: Boolean = false): HoshiAudioUpdateState = withContext(Dispatchers.IO) {
        if (!allowWhenShared && isUsingSharedAudio()) {
            return@withContext HoshiAudioUpdateState.SharedFromHoshiReader.also { _state.value = it }
        }
        if (!isCatalogAvailable()) {
            return@withContext HoshiAudioUpdateState.Failed("No setup server configured").also { _state.value = it }
        }
        _state.value = HoshiAudioUpdateState.Checking
        val next = try {
            val manifest = fetchManifest()
            when (val status = checkSetupAudioUpdate(readInstalledIdentity(), manifest.audio)) {
                SetupAudioUpdateStatus.NotInCatalog -> HoshiAudioUpdateState.NotInCatalog
                is SetupAudioUpdateStatus.UpToDate -> HoshiAudioUpdateState.UpToDate(status.asset)
                is SetupAudioUpdateStatus.NotInstalled -> HoshiAudioUpdateState.UpdateAvailable(
                    asset = status.asset,
                    isFirstInstall = true,
                    installedVersionUnknown = false,
                )
                is SetupAudioUpdateStatus.UpdateAvailable -> HoshiAudioUpdateState.UpdateAvailable(
                    asset = status.asset,
                    isFirstInstall = false,
                    installedVersionUnknown = status.installedVersionUnknown,
                )
            }
        } catch (e: CancellationException) {
            _state.value = HoshiAudioUpdateState.Idle
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to check for local audio update", e)
            HoshiAudioUpdateState.Failed(formatError(e))
        }
        _state.value = next
        next
    }

    suspend fun installOrUpdate(
        asset: SetupAsset? = null,
        allowWhenShared: Boolean = false,
    ): HoshiAudioUpdateState = withContext(Dispatchers.IO) {
        if (!allowWhenShared && isUsingSharedAudio()) {
            return@withContext HoshiAudioUpdateState.SharedFromHoshiReader.also { _state.value = it }
        }
        if (!isCatalogAvailable()) {
            return@withContext HoshiAudioUpdateState.Failed("No setup server configured").also { _state.value = it }
        }
        _state.value = HoshiAudioUpdateState.Downloading(percent = 0, installing = false)
        val result = try {
            val targetAsset = asset ?: fetchManifest().audio ?: return@withContext HoshiAudioUpdateState.NotInCatalog
                .also { _state.value = it }
            audioDir.mkdirs()
            val stagingFile = File(audioDir, "android.db.download")
            val targetFile = File(audioDir, "android.db")
            var lastPercent = -1
            downloadSetupAudioToStaging(
                catalogUrl = catalogUrl(),
                asset = targetAsset,
                stagingFile = stagingFile,
                openConnection = openConnection,
                onProgress = { pct ->
                    val clamped = pct.coerceIn(0, 100)
                    if (clamped != lastPercent) {
                        lastPercent = clamped
                        _state.value = HoshiAudioUpdateState.Downloading(percent = clamped, installing = false)
                    }
                },
            )
            _state.value = HoshiAudioUpdateState.Downloading(percent = 100, installing = true)
            if (validateStagingFile != null && !validateStagingFile.invoke(stagingFile)) {
                stagingFile.delete()
                File(stagingFile.parentFile, "${stagingFile.name}.version").delete()
                throw SetupFailure(SetupFailure.Reason.Damaged, "Downloaded audio database failed validation")
            }
            replaceFileAtomically(stagingFile, targetFile)
            onInstalled(targetFile, targetAsset)
            HoshiAudioUpdateState.Updated
        } catch (e: CancellationException) {
            _state.value = HoshiAudioUpdateState.Idle
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to download/install local audio database", e)
            HoshiAudioUpdateState.Failed(formatError(e))
        }
        _state.value = result
        result
    }

    private fun formatError(error: Exception): String = when ((error as? SetupFailure)?.reason) {
        SetupFailure.Reason.Unreachable -> "Couldn't reach the setup server. Check your internet connection."
        SetupFailure.Reason.Damaged -> "Downloaded audio database was damaged. Existing audio was kept."
        SetupFailure.Reason.Format -> "Setup catalog format isn't supported by this version of the app."
        null -> error.message?.takeIf { it.isNotBlank() } ?: "Unable to update the audio database."
    }

    companion object {
        private const val TAG = "HoshiLocalAudioUpdater"

        fun forApp(
            context: Context,
            cardData: HoshiCardData,
            preferences: WordAudioPreferences,
            wordAudioService: WordAudioService,
        ): HoshiLocalAudioUpdater = HoshiLocalAudioUpdater(
            audioDir = File(context.filesDir, "audio"),
            catalogUrl = { cardData.catalogUrl },
            isCatalogAvailable = { cardData.isAvailable },
            fetchManifest = cardData::fetchSetupManifest,
            openConnection = cardData::openSetupConnection,
            readInstalledIdentity = {
                val path = preferences.wordAudioLocalPath().get()
                val uri = preferences.wordAudioLocalUri().get()
                val version = preferences.wordAudioLocalVersion().get().takeIf { it.isNotBlank() }
                val sha256 = preferences.wordAudioLocalSha256().get().takeIf { it.isNotBlank() }
                when {
                    path.isNotBlank() -> {
                        val file = File(path)
                        if (file.isFile && file.length() > 0L) {
                            InstalledAudioIdentity(version = version, sha256 = sha256, sizeBytes = file.length())
                        } else {
                            null
                        }
                    }
                    uri.isNotBlank() -> InstalledAudioIdentity(version = version, sha256 = sha256, sizeBytes = null)
                    else -> null
                }
            },
            isUsingSharedAudio = {
                preferences.wordAudioLocalPath().get().isBlank() &&
                    preferences.wordAudioLocalUri().get().isBlank() &&
                    wordAudioService.hasSharedHoshiAudio()
            },
            onInstalled = { targetFile, asset ->
                preferences.wordAudioLocalUri().set("")
                preferences.wordAudioLocalPath().set(targetFile.absolutePath)
                preferences.wordAudioLocalVersion().set(asset.installVersion)
                preferences.wordAudioLocalSha256().set(asset.sha256)
                preferences.wordAudioLocalEnabled().set(true)
                preferences.wordAudioEnabled().set(true)
                wordAudioService.reloadLocalDatabase()
            },
        )
    }
}
