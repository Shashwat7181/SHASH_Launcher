package amirz.aidlbridge;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.RemoteException;
import android.util.Log;

import app.lawnchair.quickfeed.QuickFeedOverlay;

class BridgeImpl extends IBridge.Stub {
    private static final String TAG = "ShashwatFeedBridge";

    private final Context mContext;

    BridgeImpl(Context context, Intent launcherIntent) {
        mContext = context;
    }

    @Override
    public void bindService(final IBridgeCallback cb, int flags) {
        try {
            cb.onServiceConnected(
                    new ComponentName(mContext, BridgeService.class),
                    new QuickFeedOverlay()
            );
        } catch (RemoteException exception) {
            Log.e(TAG, "Launcher disconnected while attaching Quick Feed", exception);
        }
    }

    void disconnect() {
    }
}
