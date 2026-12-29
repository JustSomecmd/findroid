package tryout.vpn;

/** Turns the VPN on and goes away again. */
public class Main extends android.app.Activity {
    @Override
    protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        startService(new android.content.Intent(this, Tun.class));
        finish();
    }
}
