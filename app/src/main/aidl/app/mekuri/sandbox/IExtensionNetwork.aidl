package app.mekuri.sandbox;

import android.os.ParcelFileDescriptor;

/** Internal callback. The host must authenticate the isolated UID and revoke each session. */
interface IExtensionNetwork {
    byte[] get(String url);
    ParcelFileDescriptor open(String url);
}
