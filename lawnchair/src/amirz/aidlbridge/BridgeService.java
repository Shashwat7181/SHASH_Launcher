package amirz.aidlbridge;

import android.app.Service;
import android.content.Intent;
import android.net.Uri;
import android.os.IBinder;
import android.os.Process;

import java.util.HashMap;
import java.util.Map;

public class BridgeService extends Service {
    private final Map<String, BridgeImpl> mBridges = new HashMap<>();

    @Override
    public IBinder onBind(Intent intent) {
        if (intent == null
                || !"com.android.launcher3.WINDOW_OVERLAY".equals(intent.getAction())
                || intent.getData() == null) {
            return null;
        }
        Uri callerUri = intent.getData();
        String expectedAuthority = getPackageName() + ":" + Process.myUid();
        if (!"app".equals(callerUri.getScheme()) || !expectedAuthority.equals(callerUri.getEncodedAuthority())) {
            return null;
        }
        String key = intent.getDataString();
        BridgeImpl bridge = mBridges.get(key);
        if (bridge == null) {
            bridge = new BridgeImpl(getApplicationContext(), intent);
            mBridges.put(key, bridge);
        }
        return bridge;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (intent != null && intent.getDataString() != null) {
            BridgeImpl bridge = mBridges.remove(intent.getDataString());
            if (bridge != null) {
                bridge.disconnect();
            }
        }
        return false;
    }
}
