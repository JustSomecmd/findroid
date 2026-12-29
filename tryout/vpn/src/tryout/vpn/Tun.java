package tryout.vpn;

import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.util.Log;

/** A VPN as Tailscale's is: only its own addresses go through it, and it stays up without a network under it. */
public class Tun extends VpnService {
    private ParcelFileDescriptor tun;

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        if (tun == null) {
            // Null once the user, or appops here, has allowed it: this makes it the phone's VPN
            Log.i("TryoutVpn", "asks for " + VpnService.prepare(this));
            try {
                tun = new Builder().setSession("try-out").addAddress("100.64.0.2", 32).addRoute("100.64.0.0", 10).establish();
            } catch (Exception e) {
                Log.e("TryoutVpn", "no VPN", e);
            }
            Log.i("TryoutVpn", "tun " + tun);
        }
        return START_STICKY;
    }
}
