package pl.iptv.owntv.uinuvio.di

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import pl.iptv.owntv.uinuvio.adskip.AdSkipDetector
import pl.iptv.owntv.uinuvio.adskip.AdSkipMemory
import pl.iptv.owntv.uinuvio.adskip.LiveTvAdSkipController
import pl.iptv.owntv.uinuvio.catchup.NuvioAiringRace
import pl.iptv.owntv.uinuvio.catchup.NuvioArchiveOffer
import pl.iptv.owntv.uinuvio.catchup.NuvioCatchupDepth
import pl.iptv.owntv.uinuvio.catchup.NuvioCoverResolver
import pl.iptv.owntv.uinuvio.catchup.NuvioLiveRace
import pl.iptv.owntv.uinuvio.catchup.NuvioProgrammeMetaResolver
import pl.iptv.owntv.uinuvio.engine.NoOpVodMatcher
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioRamGuard
import pl.iptv.owntv.uinuvio.engine.NuvioStateStore
import pl.iptv.owntv.uinuvio.engine.NuvioVodMatcher

val uiNuvioModule = module {
    single { NuvioStateStore(androidContext(), get()) }
    single { NuvioRamGuard(androidContext(), get()) }
    single<NuvioVodMatcher> { NoOpVodMatcher() }
    single {
        NuvioEngineRepository(
            db = get(),
            channelDao = get(),
            sourceDao = get(),
            guideCache = get(),
            ftsIndexer = get(),
            router = get(),
            stateStore = get(),
            vodMatcher = get(),
            ramGuard = get(),
            customizationStore = get(),
            settingsRepository = get(),
        )
    }
    single { NuvioCatchupDepth(get(), get(), get()) }
    single { NuvioAiringRace(get(), get(), get(), get()) }
    single { NuvioLiveRace(get(), get(), get()) }
    single { NuvioArchiveOffer(get(), get()) }
    single { NuvioCoverResolver(androidContext(), get()) }
    single { NuvioProgrammeMetaResolver(androidContext(), get()) }
    single { AdSkipMemory(androidContext()) }
    single { AdSkipDetector(get(), get()) }
    single { LiveTvAdSkipController(get(), get(), get()) }
}
