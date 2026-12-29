package com.barberflow.app.update

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.barberflow.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

/**
 * Coordena no processo o ciclo completo de atualizações dentro do app:
 * faxina de arquivos antigos ao abrir, checagem automática silenciosa (máx. 1 vez / 1 h),
 * consulta manual, download com progresso, conferência do APK e instalação via `PackageInstaller`.
 */
object UpdateRuntime {
    private data class AbandonedSession(
        val target: Context?,
        val previousId: Int,
    )

    private data class OfferAcceptanceResult(
        val accepted: Boolean,
        val abandonedSession: AbandonedSession?,
    )

    private data class SecondaryActionPlan(
        val abandonedSession: AbandonedSession? = null,
        val confirmToLaunch: Intent? = null,
    )

    private val scopeLock = Any()
    private val confirmLock = Any()
    private var workScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private var startupJob: Job? = null

    private val startupCleanupDone = AtomicBoolean(false)
    private val downloadActive = AtomicBoolean(false)

    /**
     * `issuedAt` do manifesto que trouxe cada oferta que este processo já viu, por `versionCode` (caça K4a). O cache guarda UMA versão
     * só: quando a 7 o sobrescreve, o carimbo da 6, que a tela ainda mostra (esperando o diálogo do sistema), não pode se perder, senão
     * uma leitura atrasada trata a 6 como oferta sem carimbo e a retira. Só cresce para a mesma versão. Sempre sob [scopeLock].
     */
    private val offerStamps = HashMap<Int, Long>()

    @Volatile
    private var lastAppContext: Context? = null

    @Volatile
    private var activeSessionId: Int = -1

    @Volatile
    private var activeInstallUpdate: VerifiedUpdate? = null

    private var isPanelResumed: Boolean = false
    private var pendingConfirmIntent: Intent? = null
    private var pendingConfirmForResume: Boolean = false
    private var awaitingPermissionSettingsReturn: Boolean = false

    /** Costura de teste/distribuição: desligada na versão Play (`BuildConfig.SELF_UPDATE_ENABLED == false`). */
    @Volatile
    internal var selfUpdateEnabled: () -> Boolean = { BuildConfig.SELF_UPDATE_ENABLED }

    private val _state = MutableStateFlow(initialStateFromBuildConfig())
    val state: StateFlow<UpdateCheckState> = _state.asStateFlow()

    private val _availableBannerUpdate = MutableStateFlow<VerifiedUpdate?>(null)
    val availableBannerUpdate: StateFlow<VerifiedUpdate?> = _availableBannerUpdate.asStateFlow()

    /**
     * Falhas que não se resolvem repetindo o mesmo APK em cache ou a mesma URL do manifesto:
     * exigem apagar o APK em cache e consultar o manifesto novamente.
     */
    internal val refetchReasons: Set<UpdateFailureReason> = setOf(
        UpdateFailureReason.INTEGRITY_FAILED,
        UpdateFailureReason.INVALID_PACKAGE,
        UpdateFailureReason.DOWNLOAD_SECURITY,
        UpdateFailureReason.DOWNLOAD_TOO_LARGE,
        UpdateFailureReason.DOWNLOAD_UNAVAILABLE,
        UpdateFailureReason.INSTALL_INCOMPATIBLE,
        UpdateFailureReason.INSTALL_BLOCKED,
        UpdateFailureReason.INSTALL_FAILED,
    )

    @Volatile
    internal var configProvider: () -> UpdateConfiguration? = ::configuredOrNull

    /** Costura de teste: substitui a consulta ao canal, devolvendo só a versão nova (sem o carimbo `issuedAt` do manifesto). */
    @Volatile
    internal var manifestFetcher: ((UpdateConfiguration) -> VerifiedUpdate?)? = null

    /**
     * Costura de teste, como [manifestFetcher], mas devolve também o `issuedAt` do manifesto lido ([ManifestReading]): é o que a
     * consulta de verdade sempre tem, com ou sem versão nova. Vale antes de [manifestFetcher].
     */
    @Volatile
    internal var manifestReader: ((UpdateConfiguration) -> ManifestReading)? = null

    @Volatile
    internal var apkDownloader: (File, VerifiedUpdate, (DownloadProgress) -> Unit, () -> Boolean) -> File =
        ::defaultDownloadApk

    @Volatile
    internal var apkValidator: (Context, File, Int) -> ApkValidationResult = ::defaultValidateApk

    @Volatile
    internal var canInstallChecker: (Context) -> Boolean = UpdateInstaller::canRequestPackageInstalls

    @Volatile
    internal var permissionSettingsOpener: (Context) -> Boolean = UpdateInstaller::openUnknownSourcesSettings

    @Volatile
    internal var sessionAbandoner: (Context, Int) -> Unit = UpdateInstaller::abandonSession

    @Volatile
    internal var apkInstaller: (Context, File, Int, Int, (Int) -> Unit) -> Int = ::defaultInstallApk

    @Volatile
    internal var clockMillis: () -> Long = System::currentTimeMillis

    @Volatile
    internal var installedVersionCodeProvider: () -> Int = { BuildConfig.VERSION_CODE }

    init {
        UpdateInstaller.setEventListener(::handleInstallEvent)
    }

    internal fun configuredOrNull(): UpdateConfiguration? {
        if (!selfUpdateEnabled()) return null
        if (BuildConfig.UPDATE_MANIFEST_URL.isBlank() || BuildConfig.UPDATE_PUBLIC_KEY.isBlank()) {
            return null
        }
        return runCatching {
            UpdateConfiguration(BuildConfig.UPDATE_MANIFEST_URL, BuildConfig.UPDATE_PUBLIC_KEY)
        }.getOrNull()
    }

    /** Uma consulta ao canal: a versão nova (se houver) e o `issuedAt` do manifesto lido. As costuras de teste, quando definidas, mandam. */
    private fun readManifest(config: UpdateConfiguration): ManifestReading {
        manifestReader?.let { return it(config) }
        manifestFetcher?.let { return ManifestReading.withoutStamp(it(config)) }
        return defaultReadManifest(config)
    }

    private fun defaultReadManifest(config: UpdateConfiguration): ManifestReading =
        UpdateClient(config).read(
            packageName = BuildConfig.APPLICATION_ID,
            currentVersion = BuildConfig.VERSION_CODE,
            now = clockMillis,
        )

    private fun defaultDownloadApk(
        updatesDir: File,
        update: VerifiedUpdate,
        onProgress: (DownloadProgress) -> Unit,
        isCancelled: () -> Boolean,
    ): File = UpdateDownloader(updatesDir).download(
        update = update,
        onProgress = onProgress,
        isCancelled = isCancelled,
    )

    private fun defaultValidateApk(
        appContext: Context,
        apkFile: File,
        expectedVersionCode: Int,
    ): ApkValidationResult = UpdateApkValidator.validateAndDeleteOnFailure(
        apkFile = apkFile,
        expectedVersionCode = expectedVersionCode,
        inspector = AndroidApkInspector(appContext),
    )

    private fun defaultInstallApk(
        appContext: Context,
        apkFile: File,
        expectedVersionCode: Int,
        previousSessionId: Int,
        onSessionCreated: (Int) -> Unit,
    ): Int = UpdateInstaller.install(
        context = appContext,
        apkFile = apkFile,
        expectedVersionCode = expectedVersionCode,
        previousSessionId = previousSessionId,
        onSessionCreated = onSessionCreated,
    )

    internal fun initialStateFromBuildConfig(): UpdateCheckState =
        if (configuredOrNull() == null) UpdateCheckState.NotConfigured else UpdateCheckState.Idle

    private fun isBusyState(state: UpdateCheckState): Boolean =
        state is UpdateCheckState.Checking ||
            state is UpdateCheckState.Preparing ||
            state is UpdateCheckState.Downloading ||
            state is UpdateCheckState.Verifying

    private fun isOperationRunningLocked(): Boolean =
        activeJob?.isActive == true || downloadActive.get() || isBusyState(_state.value)

    /**
     * Executa faxina (1 vez por processo) e checagem automática (máx. 1 vez / 1 h, só se configurado),
     * sempre em [workScope] (independente da aba atual) e sem propagar erro de rede.
     */
    suspend fun runStartupTasks(context: Context) {
        ensureStartupTasksStarted(context).join()
    }

    internal fun ensureStartupTasksStarted(context: Context): Job {
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        return synchronized(scopeLock) {
            val existing = startupJob
            if (existing != null && existing.isActive) {
                existing
            } else {
                val job = workScope.launch(start = CoroutineStart.LAZY) {
                    val self = coroutineContext[Job]
                    try {
                        executeStartupTasks(appContext)
                    } finally {
                        synchronized(scopeLock) {
                            if (startupJob === self) {
                                startupJob = null
                            }
                        }
                    }
                }
                startupJob = job
                job.start()
                job
            }
        }
    }

    private fun executeStartupTasks(appContext: Context) {
        ensureStartupCleanup(appContext)
        if (!selfUpdateEnabled()) {
            clearInheritedUpdaterIfDisabled(appContext)
            return
        }
        val activeConfig = configProvider() ?: return
        val store = SharedPrefsUpdateCheckStore(appContext)
        val startupStore = StartupCheckTimestampStore(store, clockMillis)
        var fetchSucceeded = false
        // O que esta consulta leu do canal (inclusive o carimbo do manifesto quando não há versão nova).
        var reading: ManifestReading? = null
        val checker = UpdateAutoChecker(
            manifestUrl = activeConfig.manifestUrl,
            publicKey = activeConfig.publicKey,
            // A janela de 1 h conta também a consulta que o vigia acabou de fazer em segundo plano.
            store = startupStore,
            now = clockMillis,
            fetcher = { config ->
                val read = readManifest(config)
                if (!admitReading(appContext, read.issuedAt)) throw StaleManifestReadingException()
                reading = read
                fetchSucceeded = true
                read.update
            },
        )
        val candidate = checker.checkIfDue()
        if (fetchSucceeded) {
            val readingStamp = reading?.issuedAt ?: ManifestReading.UNKNOWN_ISSUED_AT
            val nowMs = clockMillis()
            val validCandidate = candidate?.takeIf {
                it.versionCode > installedVersionCodeProvider() && !isUpdateExpired(it, nowMs)
            }
            if (validCandidate != null) {
                val result = synchronized(scopeLock) {
                    val accepted = acceptReadingOfferLocked(appContext, validCandidate, readingStamp)
                    if (accepted.accepted) {
                        startupStore.commitSuccess(nowMs)
                    }
                    accepted
                }
                abandonSessionsOutsideLock(result.abandonedSession)
            } else {
                // Só retira o que a leitura PROVA retirado (K3b): a abertura que leu o manifesto velho enquanto o vigia anunciava o novo
                // não apaga a oferta, o cache nem o APK dele.
                var shouldClearNotice = false
                var expectedNotice: NotifiedNoticeSnapshot? = null
                val abandoned = synchronized(scopeLock) {
                    if (admitReading(appContext, readingStamp)) {
                        shouldClearNotice = true
                        val session = applyNoUpdateAvailableLocked(appContext, nowMs, readingStamp)
                        clearCachedOfferIfWithdrawn(appContext, readingStamp)
                        expectedNotice = readNotifiedSnapshotLocked(store)
                        startupStore.commitSuccess(nowMs)
                        session
                    } else {
                        null
                    }
                }
                abandonSessionsOutsideLock(abandoned)
                // A consulta deu certo e o canal não oferece versão válida: o aviso da versão retirada sai da bandeja, como no
                // vigia. Sem isto a consulta gravava `last_check`, o vigia pulava a rede e o aviso ficava até 1 h a mais.
                val noticeSnapshot = expectedNotice
                if (shouldClearNotice && noticeSnapshot != null) {
                    clearWithdrawnNotice(appContext, readingStamp, noticeSnapshot)
                }
            }
        } else {
            synchronized(scopeLock) {
                if (!isOperationRunningLocked()) {
                    val current = _state.value
                    if (current is UpdateCheckState.NeedsPermission && isUpdateExpired(current.update, clockMillis())) {
                        awaitingPermissionSettingsReturn = false
                        _availableBannerUpdate.value = null
                        runCatching { store.writeCachedUpdate(null) }
                        _state.value = UpdateCheckState.Failed(UpdateErrorKind.EXPIRED)
                    }
                }
            }
        }
    }

    internal data class NotifiedNoticeSnapshot(
        val versionCode: Int,
        val issuedAt: Long,
    )

    internal data class BackgroundNoUpdateResult(
        val admitted: Boolean,
        val noticeSnapshot: NotifiedNoticeSnapshot? = null,
    )

    private fun readNotifiedSnapshotLocked(store: SharedPrefsUpdateCheckStore?): NotifiedNoticeSnapshot? =
        store?.readLastNotifiedState()?.let {
            NotifiedNoticeSnapshot(
                versionCode = it.versionCode,
                issuedAt = it.manifestIssuedAt,
            )
        }

    /**
     * Consulta que deu certo e não achou versão válida: tira da bandeja o aviso de uma versão MAIOR que a instalada que o canal
     * já não oferece (ver [UpdateNotification.clearIfWithdrawn]). Só depois de resposta do canal: sem resposta não se sabe. [readingIssuedAt]
     * é o carimbo do manifesto que a consulta leu: leitura mais velha que o manifesto do aviso (ou sem carimbo) não limpa.
     * [expectedNotice], capturado sob [scopeLock], evita cancelar aviso mais novo ou republicado após soltar a trava. Nunca lança.
     */
    private fun clearWithdrawnNotice(
        context: Context?,
        readingIssuedAt: Long,
        expectedNotice: NotifiedNoticeSnapshot,
    ) {
        val target = context?.let { it.applicationContext ?: it } ?: lastAppContext ?: return
        runCatching {
            UpdateNotification(target).clearIfWithdrawn(
                installedVersionCode = installedVersionCodeProvider(),
                readingIssuedAt = readingIssuedAt,
                expectedNotifiedVersionCode = expectedNotice.versionCode,
                expectedNotifiedIssuedAt = expectedNotice.issuedAt,
            )
        }
    }

    /**
     * Consulta concluída sem versão nova (ou versão retirada): tira o aviso e a oferta da tela, sem atrapalhar operação em curso.
     *
     * Toda oferta que a tela ainda mostra e o canal já não tem é RETIRADA: some da tela, do cache e do disco (o APK conferido). Isso
     * inclui `InstallFailed` por um motivo que se resolve repetindo (fora de [refetchReasons]: instalação cancelada, sem rede no
     * download, memória cheia): o botão "Tentar de novo" instalava do disco o APK retirado, sem consultar o canal (caça K2c). As falhas
     * de [refetchReasons] seguem na tela com o erro (o botão delas já consulta o canal). E inclui `AwaitingConfirmation`, com o
     * diálogo do sistema aberto: a sessão é abandonada (como em [checkForUpdates]), então o diálogo não instala mais nada e o botão da
     * tela não reabre a confirmação. Só se chega aqui com uma consulta que DEU CERTO (falha de rede nunca chama isto), e uma operação
     * em curso (baixando, conferindo) não é interrompida: ela termina e a próxima consulta decide.
     */
    private fun applyNoUpdateAvailableLocked(context: Context?, nowMs: Long, readingIssuedAt: Long): AbandonedSession? {
        if (isOperationRunningLocked()) return null
        val current = _state.value
        // K3b: uma leitura MAIS VELHA que o manifesto que trouxe a oferta (CDN atrasado, consulta que começou antes de o vigia
        // anunciar a versão) não prova que o canal a retirou: a oferta, o APK e a sessão do instalador ficam.
        val onScreen = offerOnScreen(current) ?: _availableBannerUpdate.value
        if (onScreen != null && !ManifestReading.provesWithdrawal(offerIssuedAtLocked(storeFor(context), onScreen), readingIssuedAt)) return null
        _availableBannerUpdate.value = null
        return when (current) {
            is UpdateCheckState.Available -> {
                awaitingPermissionSettingsReturn = false
                discardWithdrawnOffer(context, current.update)
                _state.value = UpdateCheckState.UpToDate
                null
            }
            is UpdateCheckState.NeedsPermission -> {
                awaitingPermissionSettingsReturn = false
                discardWithdrawnOffer(context, current.update)
                _state.value = if (isUpdateExpired(current.update, nowMs)) {
                    UpdateCheckState.Failed(UpdateErrorKind.EXPIRED)
                } else {
                    UpdateCheckState.UpToDate
                }
                null
            }
            // Falha que o "Tentar de novo" resolve repetindo o MESMO APK ou a mesma URL (fora de [refetchReasons]). As de
            // [refetchReasons] ficam na tela com o erro: o botão delas apaga o APK e consulta o canal, então não instala nada.
            is UpdateCheckState.InstallFailed -> {
                if (current.reason !in refetchReasons) {
                    discardWithdrawnOffer(context, current.update)
                    _state.value = UpdateCheckState.UpToDate
                }
                null
            }
            is UpdateCheckState.AwaitingConfirmation -> {
                val abandoned = abandonActiveSessionLocked(context ?: lastAppContext)
                discardWithdrawnOffer(context, current.update)
                _state.value = UpdateCheckState.UpToDate
                abandoned
            }
            else -> null
        }
    }

    /** A oferta que o estado da tela carrega, se carrega uma. */
    private fun offerOnScreen(state: UpdateCheckState): VerifiedUpdate? = when (state) {
        is UpdateCheckState.Available -> state.update
        is UpdateCheckState.NeedsPermission -> state.update
        is UpdateCheckState.InstallFailed -> state.update
        is UpdateCheckState.AwaitingConfirmation -> state.update
        else -> null
    }

    /** O cache de atualização de [context] (ou do último contexto conhecido); `null` se ainda não há nenhum. */
    private fun storeFor(context: Context?): SharedPrefsUpdateCheckStore? {
        val target = context?.let { it.applicationContext ?: it } ?: lastAppContext ?: return null
        return runCatching { SharedPrefsUpdateCheckStore(target) }.getOrNull()
    }

    /**
     * K5: a porta de entrada de TODA leitura do canal (abertura, vigia e "Procurar atualização"). `false` = o manifesto é mais velho que
     * o mais novo que este aparelho já leu (um CDN atrasado): nada pode mudar com ele. Sem isto, uma versão RETIRADA voltava: a
     * retirada apagava a oferta com o carimbo dela, e não sobrava com o que comparar.
     *
     * Quem lê a rede chama uma vez ao receber (para a leitura velha não gastar a janela de 1 h) e quem aplica chama DE NOVO já com
     * [scopeLock]: entre as duas, outra rota pode ter lido um manifesto mais novo. Repetir não faz mal: o mesmo carimbo entra.
     */
    internal fun admitReading(context: Context?, readingIssuedAt: Long): Boolean = synchronized(scopeLock) {
        storeFor(context)?.admitManifestIssuedAt(readingIssuedAt) ?: true
    }

    /**
     * A oferta que o app tem agora: a da tela, senão a do aviso em tela, senão a do cache; a primeira que ainda vale (maior que a
     * instalada e dentro da validade). Com [scopeLock] adquirido.
     */
    private fun currentOfferLocked(store: SharedPrefsUpdateCheckStore?): VerifiedUpdate? {
        val nowMs = clockMillis()
        val installedVersion = installedVersionCodeProvider()
        return listOfNotNull(
            offerOnScreen(_state.value),
            _availableBannerUpdate.value,
            store?.let { runCatching { it.readCachedUpdate() }.getOrNull() },
        ).firstOrNull { it.versionCode > installedVersion && !isUpdateExpired(it, nowMs) }
    }

    /** A oferta guardada no cache, se ainda vale (maior que a instalada e dentro da validade). Com [scopeLock] adquirido. */
    private fun validCachedOfferLocked(store: SharedPrefsUpdateCheckStore?): VerifiedUpdate? {
        val cached = store?.let { runCatching { it.readCachedUpdate() }.getOrNull() } ?: return null
        return cached.takeIf { it.versionCode > installedVersionCodeProvider() && !isUpdateExpired(it, clockMillis()) }
    }

    /**
     * Entre a oferta da tela e a do cache, a de MAIOR carimbo (no empate, a da tela): a que fica quando uma leitura que ENTROU não prova
     * a retirada delas. Com a consulta em voo o vigia só escreve no cache, e a do cache pode ser a mais nova. Para a leitura recusada pela
     * marca d'água, ver [offerAfterStaleReadingLocked]. Com [scopeLock] adquirido.
     */
    private fun newestKnownOfferLocked(store: SharedPrefsUpdateCheckStore?): VerifiedUpdate? =
        listOfNotNull(currentOfferLocked(store), validCachedOfferLocked(store)).maxByOrNull { offerIssuedAtLocked(store, it) }

    /**
     * A consulta manual foi recusada por ser mais velha que a marca d'água: que oferta volta à tela? Só a que o manifesto mais novo já lido
     * ainda oferece. Toda leitura aceita renova o carimbo da versão que oferece ou a retira; com a consulta em voo, porém, a retirada não
     * mexe na oferta da tela nem no APK. Então oferta conhecida com carimbo ABAIXO da marca já saiu do canal: sai do cache e do disco
     * aqui, senão "Atualizar agora" a instalaria do disco, sem rede. Com [scopeLock] adquirido.
     */
    private fun offerAfterStaleReadingLocked(context: Context?): VerifiedUpdate? {
        val store = storeFor(context)
        val watermark = store?.readMaxManifestIssuedAt() ?: ManifestReading.UNKNOWN_ISSUED_AT
        val (stillOffered, withdrawn) = listOfNotNull(currentOfferLocked(store), validCachedOfferLocked(store))
            .distinctBy { it.versionCode }
            .partition { offerIssuedAtLocked(store, it) >= watermark }
        withdrawn.forEach { discardWithdrawnOffer(context, it) }
        return stillOffered.firstOrNull()
    }

    /**
     * A leitura de carimbo [readingIssuedAt] que oferece [candidate] é atrasada demais para trocar as ofertas que o app já conhece? Alguma
     * oferta conhecida (a [current], da tela ou do aviso, e a do cache) é de OUTRA versão e a leitura não prova que o canal a retirou (K4d, K4j
     * e K4l): um CDN atrasado serve um manifesto mais velho que o da oferta, e ele não a troca nem no cache. A mesma versão nunca é atrasada.
     * Com [scopeLock] adquirido.
     */
    private fun isStaleAgainstKnownOffers(
        store: SharedPrefsUpdateCheckStore?,
        candidate: VerifiedUpdate,
        readingIssuedAt: Long,
        current: VerifiedUpdate?,
    ): Boolean = listOfNotNull(current, validCachedOfferLocked(store)).distinctBy { it.versionCode }.any {
        it.versionCode != candidate.versionCode && !ManifestReading.provesWithdrawal(offerIssuedAtLocked(store, it), readingIssuedAt)
    }

    /** Guarda o carimbo da oferta [versionCode] na memória do processo. Só cresce. Com [scopeLock] adquirido. */
    private fun rememberOfferStamp(versionCode: Int, issuedAt: Long) {
        if (issuedAt <= ManifestReading.UNKNOWN_ISSUED_AT) return
        offerStamps[versionCode] = maxOf(offerStamps[versionCode] ?: ManifestReading.UNKNOWN_ISSUED_AT, issuedAt)
    }

    /**
     * `issuedAt` do manifesto que trouxe [offer]; 0 quando não se sabe. É o maior entre o que o processo lembra por versão
     * ([offerStamps]) e o que o cache guarda para ESSA versão (ou, no cache sem carimbo da 0.4.0, o do aviso da mesma versão, K4g): o
     * cache só guarda uma versão, a memória guarda a que a tela mostra (K4a). Com [scopeLock] adquirido.
     */
    private fun offerIssuedAtLocked(store: SharedPrefsUpdateCheckStore?, offer: VerifiedUpdate): Long {
        val remembered = offerStamps[offer.versionCode] ?: ManifestReading.UNKNOWN_ISSUED_AT
        val stored = store?.let { runCatching { it.readOfferIssuedAtOrNotice(offer.versionCode) }.getOrNull() } ?: ManifestReading.UNKNOWN_ISSUED_AT
        return maxOf(remembered, stored)
    }

    /**
     * Uma leitura que DEU CERTO trouxe a versão [candidate] (maior que a instalada e dentro da validade), do manifesto de carimbo
     * [readingIssuedAt]: grava a oferta no cache e, sem operação em curso, a põe na tela. Cache, carimbo e tela mudam sob [scopeLock],
     * a mesma trava da retirada (K4b). Antes de o cache ser sobrescrito, o carimbo da oferta atual vai para a memória (K4a).
     *
     * K4d: uma leitura que oferece uma versão MENOR que a oferta atual só a troca se prova que o canal a retirou (carimbo igual ou
     * maior que o da oferta, ver [ManifestReading.provesWithdrawal]): é a volta do canal para a versão anterior, que é legítima. Um CDN
     * atrasado também oferece a versão anterior, com um manifesto MAIS VELHO, e então nada muda (nem o cache). Se a troca vale, o APK
     * da versão que saiu também sai do disco.
     *
     * K4j: o simétrico. O canal voltou da 7 para a 6 e um CDN atrasado ainda serve o manifesto da 7 (mais velho que o da 6): a 7 retirada
     * não toma o lugar da 6. Vale para toda versão diferente da oferta, menor ou maior: só com carimbo igual ou maior que o da oferta.
     * Uma oferta sem carimbo conhecido não tem como ser comparada e é trocada como antes.
     *
     * K4e e K4m: se a leitura prova que a versão da sessão aberta no diálogo do sistema (AwaitingConfirmation) foi retirada, a sessão é
     * abandonada e a tela passa a oferecer a versão anterior: sem isso a dona ainda instalaria a versão retirada. Só vale para versão
     * MENOR que a da sessão (a volta do canal) e com a prova do carimbo da sessão: uma versão igual ou maior, ou uma oferta de outra
     * versão que saiu do cache, não mexe no diálogo que a dona está prestes a confirmar. Deve ser chamado com [scopeLock] adquirido.
     *
     * Devolve `false` quando a leitura foi recusada por ser atrasada (nada mudou) e `true` quando a oferta foi aceita (K4o): o vigia só
     * avisa na bandeja de uma oferta aceita.
     */
    private fun acceptReadingOfferLocked(appContext: Context, candidate: VerifiedUpdate, readingIssuedAt: Long): OfferAcceptanceResult {
        if (!admitReading(appContext, readingIssuedAt)) return OfferAcceptanceResult(accepted = false, abandonedSession = null)
        val store = storeFor(appContext)
        val current = currentOfferLocked(store)
        val currentStamp = current?.let { offerIssuedAtLocked(store, it) } ?: ManifestReading.UNKNOWN_ISSUED_AT
        val replaced = current?.takeIf { candidate.versionCode < it.versionCode }
        // K4j e K4l: qualquer versão DIFERENTE de uma oferta conhecida (a atual e a do cache) exige a prova do carimbo dela.
        if (isStaleAgainstKnownOffers(store, candidate, readingIssuedAt, current)) {
            return OfferAcceptanceResult(accepted = false, abandonedSession = null)
        }
        // K4m: a sessão do diálogo do sistema é a da versão da TELA, não a da oferta que sai do cache: só cai com versão MENOR que a dela e a
        // prova do carimbo dela. Decidido antes de o cache ser sobrescrito (o carimbo dela pode estar só nele).
        val session = (_state.value as? UpdateCheckState.AwaitingConfirmation)?.update
        val abandonSession = session != null && candidate.versionCode < session.versionCode &&
            ManifestReading.provesWithdrawal(offerIssuedAtLocked(store, session), readingIssuedAt)
        if (session != null) rememberOfferStamp(session.versionCode, offerIssuedAtLocked(store, session))
        if (current != null) rememberOfferStamp(current.versionCode, currentStamp)
        validCachedOfferLocked(store)?.let { rememberOfferStamp(it.versionCode, offerIssuedAtLocked(store, it)) }
        rememberOfferStamp(candidate.versionCode, readingIssuedAt)
        runCatching { store?.writeCachedUpdate(candidate, readingIssuedAt) }
        if (isOperationRunningLocked()) return OfferAcceptanceResult(accepted = true, abandonedSession = null)
        if (replaced != null) discardWithdrawnOffer(appContext, replaced)
        var abandoned: AbandonedSession? = null
        if (abandonSession && session != null) {
            abandoned = abandonActiveSessionLocked(appContext)
            discardWithdrawnOffer(appContext, session)
        }
        when (val state = _state.value) {
            is UpdateCheckState.NotConfigured,
            is UpdateCheckState.Idle,
            is UpdateCheckState.UpToDate,
            is UpdateCheckState.Available,
            is UpdateCheckState.Failed,
            is UpdateCheckState.InstallFailed -> {
                _availableBannerUpdate.value = candidate
                _state.value = UpdateCheckState.Available(candidate)
            }
            is UpdateCheckState.NeedsPermission -> {
                _availableBannerUpdate.value = candidate
                if (candidate != state.update) {
                    _state.value = state.copy(update = candidate)
                }
            }
            is UpdateCheckState.AwaitingConfirmation -> if (abandonSession) {
                _availableBannerUpdate.value = candidate
                _state.value = UpdateCheckState.Available(candidate)
            }
            else -> Unit
        }
        return OfferAcceptanceResult(accepted = true, abandonedSession = abandoned)
    }

    /**
     * Apaga a oferta do cache só se a leitura (que deu certo, sem versão válida) prova que o canal a retirou. Ler, decidir e gravar
     * rodam sob [scopeLock], a mesma trava de quem grava a oferta nova ([acceptReadingOfferLocked]): antes o vigia podia gravar a 7
     * entre a leitura e o `null`, e a 7 era apagada (K4b). O APK baixado da versão retirada sai junto (K4f: o vigia acordado com o app
     * fechado só apagava o cache), menos com uma operação em curso: baixar, conferir e instalar usam esse arquivo, e a consulta
     * seguinte decide. Nunca lança.
     */
    private fun clearCachedOfferIfWithdrawn(context: Context?, readingIssuedAt: Long) {
        synchronized(scopeLock) {
            runCatching {
                val store = storeFor(context) ?: return@runCatching
                val cached = store.readCachedUpdate()
                if (cached == null || ManifestReading.provesWithdrawal(offerIssuedAtLocked(store, cached), readingIssuedAt)) {
                    store.writeCachedUpdate(null)
                    if (cached != null && !isOperationRunningLocked()) {
                        deleteCachedApk(context, cached.versionCode)
                        offerStamps.remove(cached.versionCode)
                    }
                }
            }
        }
    }

    /**
     * O canal retirou [update]: apaga a oferta guardada e o APK dela (o arquivo conferido que o "Tentar de novo" instalaria). O cache
     * só é apagado se é DESTA versão: uma 7 que chegou depois e o sobrescreveu não sai com a retirada da 6 (K4a). Nunca lança.
     */
    private fun discardWithdrawnOffer(context: Context?, update: VerifiedUpdate) {
        clearCachedUpdateIfVersion(context, update.versionCode)
        deleteCachedApk(context, update.versionCode)
        offerStamps.remove(update.versionCode)
    }

    /**
     * O vigia consultou em segundo plano e a versão que ele tinha anunciado não está mais no canal: a oferta some da tela
     * também. Sem isto o aviso ficava até 1 h (a abertura do app não repete a rede dentro da janela de 1 h do vigia).
     * Devolve `false` quando a leitura é velha demais para entrar ([admitReading]) e nada mudou.
     */
    internal fun publishBackgroundNoUpdateWithNoticeSnapshot(
        context: Context,
        readingIssuedAt: Long = ManifestReading.UNKNOWN_ISSUED_AT,
    ): BackgroundNoUpdateResult {
        if (!selfUpdateEnabled()) return BackgroundNoUpdateResult(admitted = false)
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        var admitted = false
        var noticeSnapshot: NotifiedNoticeSnapshot? = null
        val abandoned = synchronized(scopeLock) {
            if (!admitReading(appContext, readingIssuedAt)) return@synchronized null
            admitted = true
            val session = applyNoUpdateAvailableLocked(appContext, clockMillis(), readingIssuedAt)
            clearCachedOfferIfWithdrawn(appContext, readingIssuedAt)
            noticeSnapshot = readNotifiedSnapshotLocked(storeFor(appContext))
            session
        }
        abandonSessionsOutsideLock(abandoned)
        return BackgroundNoUpdateResult(admitted = admitted, noticeSnapshot = noticeSnapshot)
    }

    internal fun publishBackgroundNoUpdate(context: Context, readingIssuedAt: Long = ManifestReading.UNKNOWN_ISSUED_AT): Boolean =
        publishBackgroundNoUpdateWithNoticeSnapshot(context, readingIssuedAt).admitted

    /**
     * Traz a oferta do cache para a tela. Ler, decidir e gravar rodam sob [scopeLock], a mesma trava de quem grava e retira a oferta (K4p):
     * antes a leitura ficava fora dela, e uma oferta retirada no meio voltava para a tela, ou o `null` de uma oferta vencida apagava a versão
     * válida que o vigia gravou no meio. O `null` só vale para a versão que foi lida.
     */
    private fun clearWithdrawnOnScreenLocked(
        appContext: Context,
        withdrawnUpdate: VerifiedUpdate,
    ): AbandonedSession? {
        if (_availableBannerUpdate.value?.versionCode == withdrawnUpdate.versionCode) {
            _availableBannerUpdate.value = null
        }
        val current = _state.value
        if (offerOnScreen(current)?.versionCode != withdrawnUpdate.versionCode) {
            return null
        }
        return when (current) {
            is UpdateCheckState.Available -> {
                awaitingPermissionSettingsReturn = false
                _state.value = UpdateCheckState.UpToDate
                null
            }
            is UpdateCheckState.NeedsPermission -> {
                awaitingPermissionSettingsReturn = false
                _state.value = UpdateCheckState.UpToDate
                null
            }
            is UpdateCheckState.AwaitingConfirmation -> {
                val session = abandonActiveSessionLocked(appContext)
                _state.value = UpdateCheckState.UpToDate
                session
            }
            is UpdateCheckState.InstallFailed -> {
                if (current.reason !in refetchReasons) {
                    _state.value = UpdateCheckState.UpToDate
                }
                null
            }
            else -> null
        }
    }

    private fun expireUpdateLocked(appContext: Context, expiredUpdate: VerifiedUpdate): AbandonedSession {
        awaitingPermissionSettingsReturn = false
        val abandoned = abandonActiveSessionLocked(appContext)
        val banner = _availableBannerUpdate.value
        if (banner == expiredUpdate || (banner != null && isUpdateExpired(banner, clockMillis()))) {
            _availableBannerUpdate.value = null
        }
        clearCachedUpdateIfVersion(appContext, expiredUpdate.versionCode)
        if (!isOperationRunningLocked()) {
            deleteCachedApk(appContext, expiredUpdate.versionCode)
            offerStamps.remove(expiredUpdate.versionCode)
        }
        _state.value = UpdateCheckState.Failed(UpdateErrorKind.EXPIRED)
        return abandoned
    }

    /**
     * Decide sob [scopeLock] se a retirada detectada em [hydrateCachedUpdate] deve agendar
     * [clearWithdrawnNotice] fora da trava, preservando aviso de outra oferta ainda válida
     * (ou de versão válida em tela/banner com carimbo >= [watermark]). Zero IPC e zero
     * `UpdateNotification.LOCK`.
     */
    private fun shouldClearWithdrawnNoticeInHydrateLocked(
        store: SharedPrefsUpdateCheckStore,
        installedVersion: Int,
        nowMs: Long,
        watermark: Long,
    ): Boolean {
        if (watermark <= ManifestReading.UNKNOWN_ISSUED_AT) return false
        val noticeState = store.readLastNotifiedState()
        val notifiedVersion = noticeState.versionCode
        if (notifiedVersion <= 0 || notifiedVersion <= installedVersion) return false
        if (noticeState.cleared) return false
        val noticeIssuedAt = noticeState.manifestIssuedAt
        if (noticeIssuedAt <= ManifestReading.UNKNOWN_ISSUED_AT || noticeIssuedAt >= watermark) {
            return false
        }
        val hasValidOfferOnScreen = listOfNotNull(offerOnScreen(_state.value), _availableBannerUpdate.value)
            .any { candidate ->
                candidate.versionCode > installedVersion &&
                    !isUpdateExpired(candidate, nowMs) &&
                    offerIssuedAtLocked(store, candidate) >= watermark
            }
        return !hasValidOfferOnScreen
    }

    private fun hydrateCachedUpdate(appContext: Context) {
        if (!selfUpdateEnabled() || configProvider() == null) return
        var withdrawnWatermark = ManifestReading.UNKNOWN_ISSUED_AT
        var expectedNotice: NotifiedNoticeSnapshot? = null
        var abandoned: AbandonedSession? = null
        synchronized(scopeLock) {
            val store = SharedPrefsUpdateCheckStore(appContext)
            val nowMs = clockMillis()
            val installedVersion = installedVersionCodeProvider()
            val cached = runCatching { store.readCachedUpdate() }.getOrNull()
            if (cached == null) {
                if (!isOperationRunningLocked()) {
                    val onScreen = offerOnScreen(_state.value)
                    if (onScreen != null) {
                        if (isUpdateExpired(onScreen, nowMs)) {
                            if (_state.value !is UpdateCheckState.NeedsPermission) {
                                abandoned = expireUpdateLocked(appContext, onScreen)
                            }
                        } else {
                            val stamp = offerIssuedAtLocked(store, onScreen)
                            val watermark = store.readMaxManifestIssuedAt()
                            if (stamp > ManifestReading.UNKNOWN_ISSUED_AT && stamp < watermark) {
                                discardWithdrawnOffer(appContext, onScreen)
                                abandoned = clearWithdrawnOnScreenLocked(appContext, onScreen)
                                if (shouldClearWithdrawnNoticeInHydrateLocked(store, installedVersion, nowMs, watermark)) {
                                    withdrawnWatermark = watermark
                                    expectedNotice = readNotifiedSnapshotLocked(store)
                                }
                            }
                        }
                    }
                }
                return@synchronized
            }
            if (cached.versionCode <= installedVersion || isUpdateExpired(cached, nowMs)) {
                clearCachedUpdateIfVersion(appContext, cached.versionCode)
                if (_availableBannerUpdate.value == cached) {
                    _availableBannerUpdate.value = null
                }
                return
            }
            // K4n: o carimbo do disco entra na memória do processo novo junto com a oferta; sem ele, depois de o cache sair (a instalação
            // falhou) a K4a ficava sem como saber o carimbo da oferta que a tela ainda mostra.
            rememberOfferStamp(cached.versionCode, offerIssuedAtLocked(store, cached))
            if (isOperationRunningLocked()) return
            // O processo pode ter morrido entre gravar a marca d'água e retirar a oferta: a do disco, mais velha que a marca, já saiu do
            // canal, e "Atualizar agora" a instalaria do disco, sem rede. Se foi só reassinada, a próxima consulta a traz de volta.
            val stamp = offerIssuedAtLocked(store, cached)
            val watermark = store.readMaxManifestIssuedAt()
            if (stamp > ManifestReading.UNKNOWN_ISSUED_AT && stamp < watermark) {
                discardWithdrawnOffer(appContext, cached)
                abandoned = clearWithdrawnOnScreenLocked(appContext, cached)
                val onScreen = offerOnScreen(_state.value)
                if (abandoned == null && onScreen != null && onScreen.versionCode != cached.versionCode) {
                    if (isUpdateExpired(onScreen, nowMs)) {
                        if (_state.value !is UpdateCheckState.NeedsPermission) {
                            abandoned = expireUpdateLocked(appContext, onScreen)
                        }
                    } else {
                        val onScreenStamp = offerIssuedAtLocked(store, onScreen)
                        if (onScreenStamp > ManifestReading.UNKNOWN_ISSUED_AT && onScreenStamp < watermark) {
                            discardWithdrawnOffer(appContext, onScreen)
                            abandoned = clearWithdrawnOnScreenLocked(appContext, onScreen)
                        }
                    }
                }
                if (shouldClearWithdrawnNoticeInHydrateLocked(store, installedVersion, nowMs, watermark)) {
                    withdrawnWatermark = watermark
                    expectedNotice = readNotifiedSnapshotLocked(store)
                }
                return@synchronized
            }
            when (val current = _state.value) {
                is UpdateCheckState.NotConfigured,
                is UpdateCheckState.Idle,
                is UpdateCheckState.Failed,
                is UpdateCheckState.InstallFailed -> {
                    _availableBannerUpdate.value = cached
                    _state.value = UpdateCheckState.Available(cached)
                }
                is UpdateCheckState.NeedsPermission -> {
                    if (cached.versionCode > current.update.versionCode || isUpdateExpired(current.update, nowMs)) {
                        _availableBannerUpdate.value = cached
                        _state.value = current.copy(update = cached)
                    }
                }
                else -> Unit
            }
        }
        abandonSessionsOutsideLock(abandoned)
        // O aviso dela sai da bandeja também: tocar nele não acharia versão nenhuma. Fora de [scopeLock], como nas outras retiradas.
        val noticeSnapshot = expectedNotice
        if (withdrawnWatermark > ManifestReading.UNKNOWN_ISSUED_AT && noticeSnapshot != null) {
            clearWithdrawnNotice(appContext, withdrawnWatermark, noticeSnapshot)
        }
    }

    private fun saveCachedUpdate(context: Context?, update: VerifiedUpdate, manifestIssuedAt: Long) {
        val target = context?.let { it.applicationContext ?: it } ?: lastAppContext ?: return
        runCatching { SharedPrefsUpdateCheckStore(target).writeCachedUpdate(update, manifestIssuedAt) }
    }

    private fun recordCheckDone(context: Context?) {
        val target = context?.let { it.applicationContext ?: it } ?: lastAppContext ?: return
        runCatching {
            SharedPrefsUpdateCheckStore(target).commitCheckDone(clockMillis())
        }
    }

    private fun clearCachedUpdate(context: Context?) {
        val target = context?.let { it.applicationContext ?: it } ?: lastAppContext ?: return
        runCatching { SharedPrefsUpdateCheckStore(target).writeCachedUpdate(null) }
    }

    /**
     * Apaga o cache da oferta só se ele ainda é da versão [versionCode] (K4k): o vigia pode ter gravado uma versão mais nova por cima
     * enquanto esta baixava ou era conferida, e o cache da mais nova não sai com a falha da mais velha. Ler e apagar rodam sob
     * [scopeLock], a mesma trava de quem grava a oferta (K4b); ele é reentrante, então vale de dentro e de fora da trava. Nunca lança.
     */
    private fun clearCachedUpdateIfVersion(context: Context?, versionCode: Int) {
        synchronized(scopeLock) {
            runCatching {
                val store = storeFor(context)
                if (store != null && store.readCachedVersionCode() == versionCode) store.writeCachedUpdate(null)
            }
        }
    }

    internal fun publishBackgroundUpdate(
        context: Context,
        update: VerifiedUpdate,
        manifestIssuedAt: Long = ManifestReading.UNKNOWN_ISSUED_AT,
    ): Boolean {
        if (!selfUpdateEnabled()) return false
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        val nowMs = clockMillis()
        if (update.versionCode <= installedVersionCodeProvider() || isUpdateExpired(update, nowMs)) return false
        val result = synchronized(scopeLock) { acceptReadingOfferLocked(appContext, update, manifestIssuedAt) }
        abandonSessionsOutsideLock(result.abandonedSession)
        return result.accepted
    }

    /**
     * Versão Play instalada por cima do APK (mesma chave): apaga o alarme de ~4 h e o aviso de versão nova que o
     * atualizador antigo deixou; os dois nunca mais teriam quem os atendesse. Sem efeito onde o atualizador próprio vale.
     */
    fun clearInheritedUpdaterIfDisabled(context: Context) {
        if (selfUpdateEnabled()) return
        val appContext = context.applicationContext ?: context
        UpdateBackgroundCheck.cancelAlarm(appContext)
        runCatching { UpdateNotification(appContext).clear() }
    }

    fun ensureStartupCleanup(context: Context) {
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        // K5: grava a semente (cache ou aviso de uma versão anterior do app) antes de a limpeza abaixo poder apagá-los.
        runCatching { storeFor(appContext)?.let { admitReading(appContext, it.readMaxManifestIssuedAt()) } }
        UpdateNotification.clearIfInstalled(appContext, installedVersionCodeProvider())
        hydrateCachedUpdate(appContext)
        if (!downloadActive.get() && startupCleanupDone.compareAndSet(false, true)) {
            runCatching {
                UpdateCleanup.cleanOldUpdates(
                    updatesDir = UpdateCleanup.updatesDir(appContext),
                    installedVersionCode = installedVersionCodeProvider(),
                )
            }
        }
    }

    /**
     * Faxina de APKs antigos e arquivos `.part` após `ACTION_MY_PACKAGE_REPLACED`.
     * Roda sob [scopeLock] e não faz nada enquanto houver operação em andamento, evitando
     * apagar `.part` de um download ativo.
     */
    internal fun cleanOldUpdatesAfterPackageReplaced(context: Context): Int {
        val appContext = context.applicationContext ?: context
        return synchronized(scopeLock) {
            if (isOperationRunningLocked()) {
                0
            } else {
                runCatching {
                    UpdateCleanup.cleanOldUpdates(
                        updatesDir = UpdateCleanup.updatesDir(appContext),
                        installedVersionCode = installedVersionCodeProvider(),
                    )
                }.getOrDefault(0)
            }
        }
    }

    private data class OfferCacheSnapshot(
        val watermark: Long,
        val cached: VerifiedUpdate?,
        val cachedStamp: Long,
    ) {
        fun hasNewerOfferThan(before: OfferCacheSnapshot): Boolean =
            cached != null && (
                watermark > before.watermark ||
                    cached != before.cached ||
                    cachedStamp > before.cachedStamp
                )
    }

    private fun readOfferCacheSnapshot(store: SharedPrefsUpdateCheckStore?): OfferCacheSnapshot {
        if (store == null) {
            return OfferCacheSnapshot(
                watermark = ManifestReading.UNKNOWN_ISSUED_AT,
                cached = null,
                cachedStamp = ManifestReading.UNKNOWN_ISSUED_AT,
            )
        }
        val cached = runCatching { store.readCachedUpdate() }.getOrNull()
        val cachedStamp = cached?.let {
            runCatching { store.readCachedOfferIssuedAt(it.versionCode) }.getOrNull()
        } ?: ManifestReading.UNKNOWN_ISSUED_AT
        val watermark = runCatching { store.readMaxManifestIssuedAt() }
            .getOrDefault(ManifestReading.UNKNOWN_ISSUED_AT)
        return OfferCacheSnapshot(watermark = watermark, cached = cached, cachedStamp = cachedStamp)
    }

    fun checkForUpdates(context: Context? = null) {
        if (!selfUpdateEnabled()) return
        val abandoned = synchronized(scopeLock) { checkForUpdatesLocked(context) }
        abandonSessionsOutsideLock(abandoned)
    }

    private fun checkForUpdatesLocked(context: Context? = null): AbandonedSession? {
        if (!selfUpdateEnabled()) return null
        val appContext = context?.let { it.applicationContext ?: it }
        if (appContext != null) {
            lastAppContext = appContext
        }
        val activeConfig = configProvider() ?: return null
        if (isOperationRunningLocked()) return null
        awaitingPermissionSettingsReturn = false
        val abandoned = abandonActiveSessionLocked(appContext)
        val preCheckSnapshot = readOfferCacheSnapshot(storeFor(appContext))
        _state.value = UpdateCheckState.Checking
        val job = workScope.launch(start = CoroutineStart.LAZY) {
                val self = coroutineContext[Job]
                try {
                    val reading = readManifest(activeConfig)
                    val candidate = reading.update
                    coroutineContext.ensureActive()
                    var withdrawnContext: Context? = null
                    var withdrawn = false
                    var expectedNotice: NotifiedNoticeSnapshot? = null
                    synchronized(scopeLock) {
                        if (activeJob === self) {
                            activeJob = null
                            val targetContext = appContext ?: lastAppContext
                            if (!admitReading(targetContext, reading.issuedAt)) {
                                // K5: leitura velha não prova nada, nem que o app está em dia: fica a oferta que o canal ainda tem ou "tente mais tarde".
                                val offer = offerAfterStaleReadingLocked(targetContext)
                                _availableBannerUpdate.value = offer
                                _state.value = offer?.let { UpdateCheckState.Available(it) } ?: UpdateCheckState.Failed(UpdateErrorKind.OUT_OF_VALIDITY)
                                return@synchronized
                            }
                            // Consulta manual que chegou ao fim: abrir o app e o vigia não repetem a rede dentro da hora.
                            // Só no sucesso: com falha de rede a próxima abertura ainda tenta.
                            recordCheckDone(targetContext)
                            if (candidate == null) {
                                // K4c: a mesma regra do carimbo das outras rotas. Um CDN atrasado também responde "sem versão nova", com
                                // um manifesto mais velho que o da oferta: isso não a retira. Quando a retirada é provada, sai tudo, o APK baixado junto.
                                val store = storeFor(targetContext)
                                val offer = currentOfferLocked(store)
                                if (offer == null || ManifestReading.provesWithdrawal(offerIssuedAtLocked(store, offer), reading.issuedAt)) {
                                    _availableBannerUpdate.value = null
                                    if (offer != null) discardWithdrawnOffer(targetContext, offer) else clearCachedUpdate(targetContext)
                                    _state.value = UpdateCheckState.UpToDate
                                    // A oferta que o cache guarda pode ser de OUTRA versão que a da tela: ela tem a prova dela.
                                    clearCachedOfferIfWithdrawn(targetContext, reading.issuedAt)
                                    val noticeSnapshot = readNotifiedSnapshotLocked(store)
                                    if (noticeSnapshot != null) {
                                        withdrawn = true
                                        withdrawnContext = targetContext
                                        expectedNotice = noticeSnapshot
                                    }
                                } else {
                                    val kept = newestKnownOfferLocked(store) ?: offer
                                    _availableBannerUpdate.value = kept
                                    _state.value = UpdateCheckState.Available(kept)
                                }
                            } else {
                                val store = storeFor(targetContext)
                                val current = currentOfferLocked(store)
                                val currentStamp = current?.let { offerIssuedAtLocked(store, it) } ?: ManifestReading.UNKNOWN_ISSUED_AT
                                val replaced = current?.takeIf { candidate.versionCode < it.versionCode }
                                if (current != null && isStaleAgainstKnownOffers(store, candidate, reading.issuedAt, current)) {
                                    // K4d, K4j e K4l: leitura atrasada que oferece outra versão (menor ou maior): a oferta conhecida mais nova fica, na tela e no cache.
                                    val kept = newestKnownOfferLocked(store) ?: current
                                    _availableBannerUpdate.value = kept
                                    _state.value = UpdateCheckState.Available(kept)
                                } else {
                                    if (current != null) rememberOfferStamp(current.versionCode, currentStamp)
                                    validCachedOfferLocked(store)?.let { rememberOfferStamp(it.versionCode, offerIssuedAtLocked(store, it)) }
                                    rememberOfferStamp(candidate.versionCode, reading.issuedAt)
                                    _availableBannerUpdate.value = candidate
                                    saveCachedUpdate(targetContext, candidate, reading.issuedAt)
                                    _state.value = UpdateCheckState.Available(candidate)
                                    if (replaced != null) discardWithdrawnOffer(targetContext, replaced)
                                }
                            }
                        }
                    }
                    // Fora da trava da tela: consulta manual que deu certo e não achou versão tira o aviso da versão retirada (como o vigia).
                    val noticeSnapshot = expectedNotice
                    if (withdrawn && noticeSnapshot != null) {
                        clearWithdrawnNotice(withdrawnContext, reading.issuedAt, noticeSnapshot)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (!coroutineContext.isActive) {
                        throw CancellationException("Update check cancelled").apply { initCause(error) }
                    }
                    synchronized(scopeLock) {
                        if (activeJob === self) {
                            activeJob = null
                            val kind = classifyUpdateError(error)
                            if (kind == UpdateErrorKind.SECURITY_REJECTED || kind == UpdateErrorKind.OUT_OF_VALIDITY) {
                                val targetContext = appContext ?: lastAppContext
                                val store = storeFor(targetContext)
                                val currentSnapshot = readOfferCacheSnapshot(store)
                                if (currentSnapshot.hasNewerOfferThan(preCheckSnapshot)) {
                                    val preserved = currentSnapshot.cached?.takeIf { candidate ->
                                        candidate.versionCode > installedVersionCodeProvider() &&
                                            !isUpdateExpired(candidate, clockMillis()) &&
                                            run {
                                                val stamp = offerIssuedAtLocked(store, candidate)
                                                stamp <= ManifestReading.UNKNOWN_ISSUED_AT || stamp >= currentSnapshot.watermark
                                            }
                                    }
                                    _availableBannerUpdate.value = preserved
                                    if (preserved == null) {
                                        clearCachedUpdate(targetContext)
                                    }
                                } else {
                                    _availableBannerUpdate.value = null
                                    clearCachedUpdate(targetContext)
                                }
                            }
                            _state.value = UpdateCheckState.Failed(kind)
                        }
                    }
                } finally {
                    synchronized(scopeLock) {
                        if (activeJob === self) {
                            activeJob = null
                            if (_state.value is UpdateCheckState.Checking) {
                                _state.value = UpdateCheckState.Idle
                            }
                        }
                    }
                }
            }
        activeJob = job
        job.start()
        return abandoned
    }

    /**
     * O toque em "Atualizar agora" (K4q): o botão vem de um retrato da tela (Compose); entre o toque e a trava o vigia pode ter retirado
     * a versão ou trocado a oferta. Sob [scopeLock], só inicia se a tela AINDA mostra essa versão. É a mesma ideia do "Tentar de novo"
     * (`onSecondaryAction`), que decide sob a trava com o estado de agora.
     */
    fun startUpdateIfShown(context: Context, shown: VerifiedUpdate) {
        if (!selfUpdateEnabled()) return
        val abandoned = synchronized(scopeLock) {
            if ((_state.value as? UpdateCheckState.Available)?.update != shown) return@synchronized null
            startUpdateLocked(context, shown)
        }
        abandonSessionsOutsideLock(abandoned)
    }

    /** Iniciado somente pelo toque explícito da dona em "Atualizar agora" ou "Tentar de novo". */
    fun startUpdate(context: Context, update: VerifiedUpdate) {
        if (!selfUpdateEnabled()) return
        val abandoned = synchronized(scopeLock) { startUpdateLocked(context, update) }
        abandonSessionsOutsideLock(abandoned)
    }

    private fun startUpdateLocked(context: Context, update: VerifiedUpdate): AbandonedSession? {
        if (!selfUpdateEnabled()) return null
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        if (isOperationRunningLocked()) return null
        awaitingPermissionSettingsReturn = false
        if (isUpdateExpired(update, clockMillis())) {
            val abandoned = abandonActiveSessionLocked(appContext)
            _availableBannerUpdate.value = null
            clearCachedUpdate(appContext)
            _state.value = UpdateCheckState.Failed(UpdateErrorKind.EXPIRED)
            return abandoned
        }
        if (!canInstallChecker(appContext)) {
            val abandoned = abandonActiveSessionLocked(appContext)
            _state.value = UpdateCheckState.NeedsPermission(update)
            return abandoned
        }
        beginDownloadVerifyAndInstallLocked(appContext, update)
        return null
    }

    fun openPermissionSettings(context: Context) {
        if (!selfUpdateEnabled()) return
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        val current = synchronized(scopeLock) {
            val state = _state.value as? UpdateCheckState.NeedsPermission ?: return
            awaitingPermissionSettingsReturn = true
            state
        }
        val opened = try {
            permissionSettingsOpener(context)
        } catch (error: Throwable) {
            synchronized(scopeLock) {
                awaitingPermissionSettingsReturn = false
            }
            throw error
        }
        if (!opened) {
            synchronized(scopeLock) {
                awaitingPermissionSettingsReturn = false
                // K4q: só vira falha se a tela ainda espera a permissão DESSA versão; uma retirada no meio fica "atualizado".
                if ((_state.value as? UpdateCheckState.NeedsPermission)?.update == current.update) {
                    enterInstallFailed(
                        context = appContext,
                        reason = UpdateFailureReason.PERMISSION_SETTINGS_UNAVAILABLE,
                        update = current.update,
                    )
                }
            }
        }
    }

    /**
     * Chamado no `ON_RESUME` do `UpdatePanel`:
     * - abre uma única vez o `confirmIntent` guardado se o diálogo de instalação se perdeu em segundo plano;
     * - ou confere de novo a permissão ao voltar dos Ajustes.
     */
    fun onResumeInUpdatePanel(context: Context) {
        if (!selfUpdateEnabled()) return
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        val confirmToLaunch = synchronized(confirmLock) {
            isPanelResumed = true
            if (_state.value is UpdateCheckState.AwaitingConfirmation &&
                pendingConfirmForResume &&
                pendingConfirmIntent != null
            ) {
                val intent = pendingConfirmIntent
                pendingConfirmIntent = null
                pendingConfirmForResume = false
                intent
            } else {
                null
            }
        }
        if (confirmToLaunch != null) {
            launchStoredConfirmation(context, confirmToLaunch)
            return
        }
        if (_state.value !is UpdateCheckState.NeedsPermission) return
        val abandoned = synchronized(scopeLock) {
            if (isOperationRunningLocked()) return@synchronized null
            val latest = _state.value as? UpdateCheckState.NeedsPermission ?: return@synchronized null
            val returnedFromSettings = awaitingPermissionSettingsReturn
            awaitingPermissionSettingsReturn = false
            if (isUpdateExpired(latest.update, clockMillis())) {
                val session = abandonActiveSessionLocked(appContext)
                _availableBannerUpdate.value = null
                clearCachedUpdate(appContext)
                _state.value = UpdateCheckState.Failed(UpdateErrorKind.EXPIRED)
                session
            } else if (canInstallChecker(appContext)) {
                beginDownloadVerifyAndInstallLocked(appContext, latest.update)
                null
            } else if (returnedFromSettings) {
                _state.value = latest.copy(permissionStillDenied = true)
                null
            } else {
                null
            }
        }
        abandonSessionsOutsideLock(abandoned)
    }

    /** Chamado no `ON_PAUSE` / `onDispose` do `UpdatePanel` para saber quando o painel saiu de foco. */
    fun onPauseInUpdatePanel() {
        synchronized(confirmLock) {
            isPanelResumed = false
        }
    }

    /**
     * A decisão (ler o estado da tela) e a ação (consultar, baixar, instalar) rodam sob [scopeLock], a mesma trava da retirada de uma
     * oferta (K3c). Antes o estado era lido solto e só depois `startUpdate` pegava a trava: um toque velho em "Tentar de novo" que já
     * tinha lido `InstallFailed` baixava e instalava a versão que o canal retirou no meio. Abandono de sessão e `startActivity` rodam
     * fora de [scopeLock].
     */
    fun onSecondaryAction(context: Context) {
        if (!selfUpdateEnabled()) return
        val plan = synchronized(scopeLock) { onSecondaryActionLocked(context) }
        abandonSessionsOutsideLock(plan.abandonedSession)
        if (plan.confirmToLaunch != null) {
            launchStoredConfirmation(context, plan.confirmToLaunch)
        }
    }

    private fun onSecondaryActionLocked(context: Context): SecondaryActionPlan {
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        return when (val current = _state.value) {
            is UpdateCheckState.Checking,
            is UpdateCheckState.Preparing,
            is UpdateCheckState.Downloading,
            is UpdateCheckState.Verifying -> SecondaryActionPlan()
            is UpdateCheckState.AwaitingConfirmation -> {
                val confirmToLaunch = synchronized(confirmLock) {
                    val intent = pendingConfirmIntent
                    pendingConfirmIntent = null
                    pendingConfirmForResume = false
                    intent
                }
                if (confirmToLaunch != null) {
                    SecondaryActionPlan(confirmToLaunch = confirmToLaunch)
                } else {
                    SecondaryActionPlan(abandonedSession = startUpdateLocked(context, current.update))
                }
            }
            is UpdateCheckState.InstallFailed -> {
                if (current.reason in refetchReasons || isUpdateExpired(current.update, clockMillis())) {
                    deleteCachedApk(appContext, current.update.versionCode)
                    if (_availableBannerUpdate.value == current.update) {
                        _availableBannerUpdate.value = null
                    }
                    clearCachedUpdateIfVersion(appContext, current.update.versionCode)
                    SecondaryActionPlan(abandonedSession = checkForUpdatesLocked(appContext))
                } else {
                    SecondaryActionPlan(abandonedSession = startUpdateLocked(context, current.update))
                }
            }
            else -> SecondaryActionPlan(abandonedSession = checkForUpdatesLocked(appContext))
        }
    }

    private fun launchStoredConfirmation(context: Context, confirmIntent: Intent) {
        val failure = UpdateInstaller.launchConfirmationIntent(context, confirmIntent)
        if (failure != null) {
            val abandoned = synchronized(scopeLock) {
                val update = activeInstallUpdate
                    ?: (_state.value as? UpdateCheckState.AwaitingConfirmation)?.update
                val session = abandonActiveSessionLocked(context)
                if (update != null) {
                    enterInstallFailed(context, failure, update)
                }
                session
            }
            abandonSessionsOutsideLock(abandoned)
        }
    }

    private fun clearPendingConfirmation() {
        synchronized(confirmLock) {
            pendingConfirmIntent = null
            pendingConfirmForResume = false
        }
    }

    private fun deleteCachedApk(context: Context?, versionCode: Int) {
        val target = context?.let { it.applicationContext ?: it } ?: lastAppContext ?: return
        runCatching {
            val updatesDir = UpdateCleanup.updatesDir(target)
            File(updatesDir, "$versionCode.apk").delete()
            File(updatesDir, "$versionCode.apk.part").delete()
        }
    }

    private fun enterInstallFailed(context: Context?, reason: UpdateFailureReason, update: VerifiedUpdate) {
        if (reason in refetchReasons) {
            deleteCachedApk(context, update.versionCode)
            if (_availableBannerUpdate.value == update) {
                _availableBannerUpdate.value = null
            }
            clearCachedUpdateIfVersion(context, update.versionCode)
        }
        _state.value = UpdateCheckState.InstallFailed(reason, update)
    }

    /** Limpa ponteiros da sessão ativa sob [scopeLock]; chamar [abandonSessionsOutsideLock] fora da trava. */
    private fun abandonActiveSessionLocked(context: Context?): AbandonedSession {
        clearPendingConfirmation()
        val previousId = activeSessionId
        activeSessionId = -1
        activeInstallUpdate = null
        val target = context?.let { it.applicationContext ?: it } ?: lastAppContext
        return AbandonedSession(target = target, previousId = previousId)
    }

    private fun abandonSessionsOutsideLock(abandoned: AbandonedSession?) {
        if (abandoned != null && abandoned.previousId != -1 && abandoned.target != null) {
            sessionAbandoner(abandoned.target, abandoned.previousId)
        }
    }

    /** Deve ser chamado com [scopeLock] adquirido e nenhuma outra operação ativa. */
    private fun beginDownloadVerifyAndInstallLocked(appContext: Context, update: VerifiedUpdate) {
        if (!downloadActive.compareAndSet(false, true)) return
        _state.value = UpdateCheckState.Preparing(update)
        val job = workScope.launch(start = CoroutineStart.LAZY) {
            val self = coroutineContext[Job]
            try {
                val initialAbandoned = synchronized(scopeLock) { abandonActiveSessionLocked(appContext) }
                abandonSessionsOutsideLock(initialAbandoned)
                val previousSessionId = initialAbandoned.previousId
                coroutineContext.ensureActive()
                val updatesDir = UpdateCleanup.updatesDir(appContext)
                val cachedApk = File(updatesDir, "${update.versionCode}.apk")
                val apkFile = if (cachedApk.isFile && verifyFileSha256(cachedApk, update.sha256)) {
                    cachedApk
                } else {
                    cachedApk.delete()
                    _state.value = UpdateCheckState.Downloading(update, bytesDownloaded = 0L, totalBytes = null)
                    var lastPublishedPercent = -1
                    var lastPublishedAtMs = 0L
                    apkDownloader(
                        updatesDir,
                        update,
                        { progress ->
                            if (self == null || self.isActive) {
                                val nowMs = clockMillis()
                                val percent = progress.totalBytes?.takeIf { it > 0L }?.let { total ->
                                    ((progress.bytesDownloaded.coerceIn(0L, total) * 100L) / total).toInt()
                                }
                                val shouldEmit = when {
                                    percent != null -> percent != lastPublishedPercent
                                    else -> lastPublishedAtMs == 0L || (nowMs - lastPublishedAtMs) >= 200L
                                }
                                if (shouldEmit) {
                                    if (percent != null) lastPublishedPercent = percent
                                    lastPublishedAtMs = nowMs
                                    _state.value = UpdateCheckState.Downloading(
                                        update = update,
                                        bytesDownloaded = progress.bytesDownloaded,
                                        totalBytes = progress.totalBytes,
                                    )
                                }
                            }
                        },
                        { self?.isActive == false },
                    )
                }

                coroutineContext.ensureActive()
                _state.value = UpdateCheckState.Verifying(update)
                if (!verifyFileSha256(apkFile, update.sha256)) {
                    apkFile.delete()
                    synchronized(scopeLock) {
                        if (activeJob === self) {
                            enterInstallFailed(appContext, UpdateFailureReason.INTEGRITY_FAILED, update)
                        }
                    }
                    return@launch
                }

                val validation = apkValidator(appContext, apkFile, update.versionCode)
                coroutineContext.ensureActive()
                if (validation is ApkValidationResult.Invalid) {
                    synchronized(scopeLock) {
                        if (activeJob === self) {
                            enterInstallFailed(appContext, classifyApkValidationFailure(validation.reason), update)
                        }
                    }
                    return@launch
                }

                if (!canInstallChecker(appContext)) {
                    val permAbandoned = synchronized(scopeLock) {
                        if (activeJob === self) {
                            awaitingPermissionSettingsReturn = false
                            _state.value = UpdateCheckState.NeedsPermission(update)
                            abandonActiveSessionLocked(appContext)
                        } else {
                            null
                        }
                    }
                    abandonSessionsOutsideLock(permAbandoned)
                    return@launch
                }

                coroutineContext.ensureActive()
                val shouldAbortBeforeInstall = synchronized(scopeLock) {
                    if (activeJob !== self || self?.isActive == false) {
                        if (activeJob === self && activeSessionId == -1) {
                            activeInstallUpdate = null
                        }
                        true
                    } else {
                        activeInstallUpdate = update
                        false
                    }
                }
                if (shouldAbortBeforeInstall) return@launch

                var obsoleteCreatedSessionId = -1
                apkInstaller(
                    appContext,
                    apkFile,
                    update.versionCode,
                    previousSessionId,
                ) { sessionId ->
                    synchronized(scopeLock) {
                        if (activeJob === self && self?.isActive != false) {
                            activeSessionId = sessionId
                        } else {
                            if (activeJob === self && activeSessionId == -1) {
                                activeInstallUpdate = null
                            }
                            obsoleteCreatedSessionId = sessionId
                        }
                    }
                }
                if (obsoleteCreatedSessionId >= 0) {
                    abandonSessionsOutsideLock(AbandonedSession(appContext, obsoleteCreatedSessionId))
                    return@launch
                }
                synchronized(scopeLock) {
                    if (activeJob === self && _state.value is UpdateCheckState.Verifying) {
                        _state.value = UpdateCheckState.AwaitingConfirmation(update)
                    }
                }
            } catch (cancelled: CancellationException) {
                val abandoned = synchronized(scopeLock) {
                    if (activeJob === self) abandonActiveSessionLocked(appContext) else null
                }
                abandonSessionsOutsideLock(abandoned)
                throw cancelled
            } catch (downloadError: UpdateDownloadException) {
                val cancelledByFailure = downloadError.failure == UpdateDownloadFailure.CANCELLED || !coroutineContext.isActive
                val abandoned = synchronized(scopeLock) {
                    if (activeJob === self) {
                        if (cancelledByFailure) {
                            abandonActiveSessionLocked(appContext)
                        } else {
                            enterInstallFailed(appContext, classifyDownloadFailure(downloadError), update)
                            null
                        }
                    } else {
                        null
                    }
                }
                abandonSessionsOutsideLock(abandoned)
                if (cancelledByFailure) {
                    throw CancellationException("Download cancelled").apply { initCause(downloadError) }
                }
            } catch (error: Exception) {
                val cancelledNow = !coroutineContext.isActive
                val abandoned = synchronized(scopeLock) {
                    if (activeJob === self) {
                        val session = abandonActiveSessionLocked(appContext)
                        if (!cancelledNow) {
                            enterInstallFailed(appContext, classifyInstallException(error), update)
                        }
                        session
                    } else {
                        null
                    }
                }
                abandonSessionsOutsideLock(abandoned)
                if (cancelledNow) {
                    throw CancellationException("Update cancelled").apply { initCause(error) }
                }
            } finally {
                synchronized(scopeLock) {
                    if (activeJob === self) {
                        downloadActive.set(false)
                        activeJob = null
                        if (activeSessionId == -1) {
                            activeInstallUpdate = null
                        }
                        if (isBusyState(_state.value)) {
                            _state.value = UpdateCheckState.Available(update)
                        }
                    }
                }
            }
        }
        activeJob = job
        job.start()
    }

    /**
     * Evento do instalador do sistema. Confere a sessão e escreve o estado sob [scopeLock] (K3c): a retirada de uma oferta abandona a
     * sessão e põe a tela em "atualizado" sob a mesma trava, e um evento atrasado que já tinha passado da conferência escrevia
     * `InstallFailed`/`AwaitingConfirmation` da versão retirada por cima. Com a trava, ou ele vê a sessão abandonada (`-1`) e some, ou
     * aplica antes da retirada e a retirada vem depois.
     */
    private fun handleInstallEvent(event: InstallCallbackEvent) {
        if (!selfUpdateEnabled()) return
        val abandoned = synchronized(scopeLock) { handleInstallEventLocked(event) }
        abandonSessionsOutsideLock(abandoned)
    }

    private fun handleInstallEventLocked(event: InstallCallbackEvent): AbandonedSession? {
        val expectedSession = activeSessionId
        if (expectedSession == -1) {
            return null
        }
        if (event.sessionId != -1 && event.sessionId != expectedSession) {
            return null
        }
        val update = activeInstallUpdate
            ?: (_state.value as? UpdateCheckState.AwaitingConfirmation)?.update
            ?: return null

        return when (event) {
            is InstallCallbackEvent.PendingUserAction -> {
                synchronized(confirmLock) {
                    pendingConfirmIntent = event.confirmIntent?.let { Intent(it) }
                    pendingConfirmForResume = event.confirmIntent != null &&
                        (!isPanelResumed || !event.launchedFromReceiver)
                }
                _state.value = UpdateCheckState.AwaitingConfirmation(update)
                null
            }
            is InstallCallbackEvent.Succeeded -> {
                clearPendingConfirmation()
                activeSessionId = -1
                activeInstallUpdate = null
                _availableBannerUpdate.value = null
                clearCachedUpdate(lastAppContext)
                lastAppContext?.let { UpdateNotification(it).clear() }
                _state.value = UpdateCheckState.Installed(update)
                null
            }
            is InstallCallbackEvent.Failed -> {
                val target = lastAppContext
                val store = storeFor(target)
                val watermark = store?.readMaxManifestIssuedAt() ?: ManifestReading.UNKNOWN_ISSUED_AT
                val stamp = offerIssuedAtLocked(store, update)
                if (target != null && isUpdateExpired(update, clockMillis())) {
                    expireUpdateLocked(target, update)
                } else if (target != null && stamp > ManifestReading.UNKNOWN_ISSUED_AT && stamp < watermark) {
                    val abandoned = abandonActiveSessionLocked(target)
                    discardWithdrawnOffer(target, update)
                    val other = validCachedOfferLocked(store)?.takeIf { otherOffer ->
                        otherOffer.versionCode != update.versionCode &&
                            offerIssuedAtLocked(store, otherOffer).let { s ->
                                s <= ManifestReading.UNKNOWN_ISSUED_AT || s >= watermark
                            }
                    }
                    if (other != null) {
                        rememberOfferStamp(other.versionCode, offerIssuedAtLocked(store, other))
                        _availableBannerUpdate.value = other
                        _state.value = UpdateCheckState.Available(other)
                    } else {
                        if (_availableBannerUpdate.value?.versionCode == update.versionCode) {
                            _availableBannerUpdate.value = null
                        }
                        _state.value = UpdateCheckState.UpToDate
                    }
                    abandoned
                } else {
                    clearPendingConfirmation()
                    activeSessionId = -1
                    activeInstallUpdate = null
                    enterInstallFailed(target, event.reason, update)
                    null
                }
            }
        }
    }

    /** Costura de teste: segura a trava da tela, como a retirada de uma oferta em andamento. */
    internal fun <T> withScopeLockForTest(block: () -> T): T = synchronized(scopeLock) { block() }

    /** Costura de teste: informa qual atualização está marcada como instalação ativa sob [scopeLock]. */
    internal fun activeInstallUpdateForTest(): VerifiedUpdate? = synchronized(scopeLock) {
        activeInstallUpdate
    }

    /** Costura de teste: cancela [activeJob] mantendo ponteiros, reproduzindo cancelamento antes do `finally`. */
    internal fun cancelActiveJobForTest() {
        synchronized(scopeLock) {
            activeJob?.cancel()
        }
    }

    /** Costura de teste: aguarda até que jobs em voo de [UpdateRuntime] terminem. */
    internal fun awaitIdleForTest(timeoutMs: Long = 5_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val idle = synchronized(scopeLock) {
                activeJob?.isActive != true && startupJob?.isActive != true && !downloadActive.get()
            }
            if (idle) return
            Thread.sleep(10L)
        }
    }

    internal fun resetForTest() {
        synchronized(scopeLock) {
            activeJob?.cancel()
            activeJob = null
            startupJob?.cancel()
            startupJob = null
            awaitingPermissionSettingsReturn = false
            offerStamps.clear()
            workScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }
        synchronized(confirmLock) {
            isPanelResumed = false
            pendingConfirmIntent = null
            pendingConfirmForResume = false
        }
        startupCleanupDone.set(false)
        downloadActive.set(false)
        lastAppContext = null
        activeSessionId = -1
        activeInstallUpdate = null
        selfUpdateEnabled = { BuildConfig.SELF_UPDATE_ENABLED }
        configProvider = ::configuredOrNull
        manifestFetcher = null
        manifestReader = null
        apkDownloader = ::defaultDownloadApk
        apkValidator = ::defaultValidateApk
        canInstallChecker = UpdateInstaller::canRequestPackageInstalls
        permissionSettingsOpener = UpdateInstaller::openUnknownSourcesSettings
        sessionAbandoner = UpdateInstaller::abandonSession
        apkInstaller = ::defaultInstallApk
        clockMillis = System::currentTimeMillis
        installedVersionCodeProvider = { BuildConfig.VERSION_CODE }
        _availableBannerUpdate.value = null
        _state.value = initialStateFromBuildConfig()
        UpdateBackgroundCheck.resetForTest()
        UpdateInstaller.setEventListener(::handleInstallEvent)
    }

    internal fun setAwaitingInstallForTest(update: VerifiedUpdate, sessionId: Int) {
        activeInstallUpdate = update
        activeSessionId = sessionId
        _state.value = UpdateCheckState.AwaitingConfirmation(update)
    }

    internal fun setAvailableUpdateForTest(update: VerifiedUpdate?) {
        _availableBannerUpdate.value = update
        if (update != null) {
            _state.value = UpdateCheckState.Available(update)
        }
    }

    internal fun setInstallFailedForTest(reason: UpdateFailureReason, update: VerifiedUpdate) {
        _state.value = UpdateCheckState.InstallFailed(reason, update)
    }
}

/**
 * Roda faxina + checagem automática (1 h, silenciosa e só se configurado) ao entrar na tela inicial
 * e expõe a versão disponível para o aviso discreto "Nova versão disponível".
 */
@Composable
internal fun rememberAvailableUpdate(): State<VerifiedUpdate?> {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        try {
            UpdateRuntime.runStartupTasks(context)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Checagem automática nunca trava a tela nem exibe erro de rede.
        }
    }
    val rawState = UpdateRuntime.availableBannerUpdate.collectAsState()
    return remember(rawState) {
        derivedStateOf {
            rawState.value?.takeUnless { isUpdateExpired(it, UpdateRuntime.clockMillis()) }
        }
    }
}
