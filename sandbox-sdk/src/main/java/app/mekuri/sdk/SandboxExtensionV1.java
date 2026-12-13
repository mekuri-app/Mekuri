package app.mekuri.sdk;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Experimental data-only interface executed in an Android isolated process.
 * This interface is not compatible with existing APK extensions.
 * The request and response protocol is not finalized; do not publish extensions against it yet.
 */
public interface SandboxExtensionV1 {
    String invoke(String request, SandboxNetwork network) throws Exception;

    /** Writes one opaque media reference to a bounded host pipe. */
    default void writeMedia(String request, SandboxNetwork network, OutputStream output) throws Exception {
        throw new IOException("This extension does not support media");
    }
}
