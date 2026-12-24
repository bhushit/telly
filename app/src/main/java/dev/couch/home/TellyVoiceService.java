package dev.couch.home;

import android.service.voice.VoiceInteractionService;

/**
 * Registers Telly as the TV's digital assistant so pressing the remote's Mic button from any app
 * opens Telly's voice overlay ({@link VoiceActivity}). Enabled once over adb.
 */
public final class TellyVoiceService extends VoiceInteractionService {
    @Override public void onReady() {
        super.onReady();
    }
}
