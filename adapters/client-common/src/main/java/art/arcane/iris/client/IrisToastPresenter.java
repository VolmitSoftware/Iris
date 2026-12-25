package art.arcane.iris.client;

import art.arcane.volmlib.nativelib.client.ClientToastKind;
import art.arcane.volmlib.nativelib.minecraft26_2.client.NativeClientAccess;

/**
 * CLIENT DIST ONLY. See {@link IrisClientHud} for why the dist marker is a javadoc contract plus a bytecode
 * test rather than an @Environment annotation.
 */
public final class IrisToastPresenter {
    private IrisToastPresenter() {
    }

    public static void pump() {
        if (!NativeClientAccess.guiPresent()) {
            return;
        }
        IrisClientToasts toasts = IrisClient.toasts();
        IrisClientToasts.Pending next = toasts.poll();
        while (next != null) {
            NativeClientAccess.toast(next.failed() ? ClientToastKind.ERROR : ClientToastKind.SUCCESS, next.title(), next.body());
            next = toasts.poll();
        }
    }
}
