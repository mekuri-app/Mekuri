package app.mekuri.sdk;

import java.io.IOException;
import java.io.InputStream;

/** Experimental, host-brokered network access; implementation and grants are supplied by the host. */
public interface SandboxNetwork {
    byte[] get(String url) throws IOException;

    /** Opens a bounded host-brokered response. Closing the stream releases the pipe. */
    default InputStream open(String url) throws IOException {
        throw new IOException("Streaming is not supported by this host");
    }
}
