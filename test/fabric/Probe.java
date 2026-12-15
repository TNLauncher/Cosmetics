package probe;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

public final class Probe implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        Hooks.verify();
    }
}
