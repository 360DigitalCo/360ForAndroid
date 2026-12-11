package com.search360.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.RemoteException;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import java.util.List;

/**
 * Android only lists a voice-interaction app as an assistant when it also names a recognition service, and choosing an assistant
 * can make this service the phone's speech recogniser. So it does real work: it hands every request to another installed
 * recogniser and passes the results back, and dictation elsewhere keeps working.
 */
public class AuraRecognitionService extends RecognitionService {
    private SpeechRecognizer delegate;

    private ComponentName other() {
        Context c = this;
        List<ResolveInfo> l = c.getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0);
        for (ResolveInfo r : l) {
            if (r.serviceInfo != null && !c.getPackageName().equals(r.serviceInfo.packageName)) return new ComponentName(r.serviceInfo.packageName, r.serviceInfo.name);
        }
        return null;
    }

    @Override protected void onStartListening(Intent intent, final Callback cb) {
        ComponentName target = other();
        if (target == null) { fail(cb, SpeechRecognizer.ERROR_CLIENT); return; }
        release();
        try {
            delegate = SpeechRecognizer.createSpeechRecognizer(this, target);
            delegate.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) { try { cb.readyForSpeech(p); } catch (RemoteException e) { /* client gone */ } }
                public void onBeginningOfSpeech() { try { cb.beginningOfSpeech(); } catch (RemoteException e) { /* client gone */ } }
                public void onRmsChanged(float v) { try { cb.rmsChanged(v); } catch (RemoteException e) { /* client gone */ } }
                public void onBufferReceived(byte[] b) { try { cb.bufferReceived(b); } catch (RemoteException e) { /* client gone */ } }
                public void onEndOfSpeech() { try { cb.endOfSpeech(); } catch (RemoteException e) { /* client gone */ } }
                public void onError(int e) { fail(cb, e); }
                public void onResults(Bundle b) { try { cb.results(b); } catch (RemoteException e) { /* client gone */ } }
                public void onPartialResults(Bundle b) { try { cb.partialResults(b); } catch (RemoteException e) { /* client gone */ } }
                public void onEvent(int t, Bundle b) {}
            });
            delegate.startListening(intent);
        } catch (Exception e) { fail(cb, SpeechRecognizer.ERROR_CLIENT); }
    }

    private void fail(Callback cb, int code) { try { cb.error(code); } catch (RemoteException e) { /* client gone */ } }

    @Override protected void onStopListening(Callback cb) { if (delegate != null) delegate.stopListening(); }
    @Override protected void onCancel(Callback cb) { release(); }
    @Override public void onDestroy() { release(); super.onDestroy(); }

    private void release() { if (delegate != null) { try { delegate.destroy(); } catch (Exception e) { /* ignore */ } delegate = null; } }
}
