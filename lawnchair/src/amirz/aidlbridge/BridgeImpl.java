package amirz.aidlbridge;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
import android.os.IBinder;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

class BridgeImpl extends IBridge.Stub {
    private static final String TAG = "ShashwatFeedBridge";
    private static final String GOOGLE_FEED_PACKAGE = "com.google.android.googlequicksearchbox";
    private static final String GOOGLE_FEED_ACTION = "com.android.launcher3.WINDOW_OVERLAY";

    private final Context mContext;
    private final Intent mIntent;
    private final Set<ServiceConnection> mConnections = Collections.synchronizedSet(new HashSet<>());

    BridgeImpl(Context context, Intent launcherIntent) {
        mContext = context;
        Uri caller = launcherIntent.getData();
        mIntent = launcherIntent.cloneFilter();
        mIntent.setAction(GOOGLE_FEED_ACTION);
        mIntent.setPackage(GOOGLE_FEED_PACKAGE);

        if (caller != null) {
            Uri providerUri = caller.buildUpon()
                    .encodedAuthority(context.getPackageName() + ":" + Process.myUid())
                    .build();
            mIntent.setData(providerUri);
        }
    }

    @Override
    public void bindService(final IBridgeCallback cb, int flags) {
        ServiceConnection connection = new ServiceConnection() {
            private boolean mConnected;

            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                if (!mConnected) {
                    mConnected = true;
                    try {
                        cb.onServiceConnected(name, service);
                    } catch (RemoteException exception) {
                        Log.e(TAG, "Launcher disconnected while attaching Google Feed", exception);
                        disconnect();
                    }
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                if (mConnected) {
                    mConnected = false;
                    try {
                        cb.onServiceDisconnected(name);
                    } catch (RemoteException exception) {
                        Log.w(TAG, "Launcher disconnected while detaching Google Feed", exception);
                    }
                }
            }
        };

        if (mContext.bindService(mIntent, connection, flags)) {
            mConnections.add(connection);
        } else {
            try {
                cb.onServiceDisconnected(null);
            } catch (RemoteException exception) {
                Log.e(TAG, "Launcher disconnected before Google Feed connected", exception);
            }
        }
    }

    void disconnect() {
        synchronized (mConnections) {
            for (ServiceConnection connection : mConnections) {
                mContext.unbindService(connection);
            }
            mConnections.clear();
        }
    }
}
