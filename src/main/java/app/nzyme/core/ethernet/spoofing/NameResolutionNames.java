package app.nzyme.core.ethernet.spoofing;

import java.util.Locale;
import java.util.regex.Pattern;

public class NameResolutionNames {

    /*
     * Browsers hide local addresses in WebRTC behind a random mDNS name per session (a version 4 UUID) and answer
     * for it themselves. Used on lowercase names, in Java and in PostgreSQL.
     */
    public static final String WEBRTC_MDNS_NAME_REGEX =
            "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}\\.local$";

    private static final Pattern WEBRTC_MDNS_NAME = Pattern.compile(WEBRTC_MDNS_NAME_REGEX);

    public static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public static boolean isWebRtcName(String protocol, String normalizedName) {
        return NameResolutionProtocol.MDNS.name().equals(protocol)
                && WEBRTC_MDNS_NAME.matcher(normalizedName).matches();
    }

}
