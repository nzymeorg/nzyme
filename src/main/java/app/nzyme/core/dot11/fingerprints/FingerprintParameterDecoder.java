package app.nzyme.core.dot11.fingerprints;

import com.google.common.base.Joiner;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.io.BaseEncoding;
import jakarta.annotation.Nullable;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Everything here reads bytes that came from the network. No value is trusted to have the length its element should have.
public class FingerprintParameterDecoder {

    public record Field(String name, String value) {}

    public static final String UNNAMED_BITS = "Bits Without Name";

    private static final BaseEncoding HEX = BaseEncoding.base16().lowerCase();
    private static final int HT_CAPABILITIES_LENGTH = 26;
    private static final int BASIC_RATE = 0x80;
    private static final int LOWEST_MEMBERSHIP_SELECTOR = 122;
    private static final Map<Integer, String> MEMBERSHIP_SELECTORS = Map.of(
            122, "HE PHY", 123, "SAE Hash-to-Element Only", 126, "VHT PHY", 127, "HT PHY"
    );
    private static final int RSN_ELEMENT = 48;
    private static final int VENDOR_ELEMENT = 221;
    private static final int RSNX_ELEMENT = 244;
    private static final int MOBILITY_DOMAIN_ELEMENT = 54;
    private static final byte[] WPA_OUI_AND_TYPE = new byte[]{0x00, 0x50, (byte) 0xf2, 0x01};
    private static final byte[] RSN_OVERRIDE_OUI_AND_TYPE = new byte[]{0x50, 0x6f, (byte) 0x9a, 0x28};
    private static final byte[] RSN_OVERRIDE_2_OUI_AND_TYPE = new byte[]{0x50, 0x6f, (byte) 0x9a, 0x29};
    private static final byte[] RSNX_OVERRIDE_OUI_AND_TYPE = new byte[]{0x50, 0x6f, (byte) 0x9a, 0x2a};
    private static final int MAX_UNNAMED_BITS_LISTED = 16;

    private static final Map<Integer, String> EXTENDED_CAPABILITIES = Map.ofEntries(
            Map.entry(0, "20/40 BSS Coexistence Management"), Map.entry(2, "Extended Channel Switching"),
            Map.entry(4, "PSMP"), Map.entry(6, "S-PSMP"), Map.entry(7, "Event"), Map.entry(8, "Diagnostics"),
            Map.entry(9, "Multicast Diagnostics"), Map.entry(10, "Location Tracking"), Map.entry(11, "FMS"),
            Map.entry(12, "Proxy ARP Service"), Map.entry(13, "Collocated Interference Reporting"),
            Map.entry(14, "Civic Location"), Map.entry(15, "Geospatial Location"), Map.entry(16, "TFS"),
            Map.entry(17, "WNM Sleep Mode"), Map.entry(18, "TIM Broadcast"), Map.entry(19, "BSS Transition"),
            Map.entry(20, "QoS Traffic Capability"), Map.entry(21, "AC Station Count"), Map.entry(22, "Multiple BSSID"),
            Map.entry(23, "Timing Measurement"), Map.entry(24, "Channel Usage"), Map.entry(25, "SSID List"),
            Map.entry(26, "DMS"), Map.entry(27, "UTC TSF Offset"), Map.entry(28, "TPU Buffer STA"),
            Map.entry(29, "TDLS Peer PSM"), Map.entry(30, "TDLS Channel Switching"), Map.entry(31, "Interworking"),
            Map.entry(32, "QoS Map"), Map.entry(33, "EBR"), Map.entry(34, "SSPN Interface"),
            Map.entry(36, "MSGCF Capability"), Map.entry(37, "TDLS"), Map.entry(38, "TDLS Prohibited"),
            Map.entry(39, "TDLS Channel Switching Prohibited"), Map.entry(40, "Reject Unadmitted Frame"),
            Map.entry(41, "Service Interval Granularity"), Map.entry(42, "Service Interval Granularity"),
            Map.entry(43, "Service Interval Granularity"), Map.entry(44, "Identifier Location"),
            Map.entry(45, "U-APSD Coexistence"), Map.entry(46, "WNM Notification"), Map.entry(47, "QAB Capability"),
            Map.entry(48, "UTF-8 SSID"), Map.entry(49, "QMF Activated"), Map.entry(50, "QMF Reconfiguration Activated"),
            Map.entry(51, "Robust AV Streaming"), Map.entry(52, "Advanced GCR"), Map.entry(53, "Mesh GCR"),
            Map.entry(54, "SCS"), Map.entry(55, "QLoad Report"), Map.entry(56, "Alternate EDCA"),
            Map.entry(57, "Unprotected TXOP Negotiation"), Map.entry(58, "Protected TXOP Negotiation"),
            Map.entry(60, "Protected QLoad Report"), Map.entry(61, "TDLS Wider Bandwidth"),
            Map.entry(62, "Operating Mode Notification"), Map.entry(63, "Max Number of MSDUs in A-MSDU"),
            Map.entry(64, "Max Number of MSDUs in A-MSDU"), Map.entry(65, "Channel Schedule Management"),
            Map.entry(66, "Geodatabase Inband Enabling Signal"), Map.entry(67, "Network Channel Control"),
            Map.entry(68, "White Space Map"), Map.entry(69, "Channel Availability Query"),
            Map.entry(70, "Fine Timing Measurement Responder"), Map.entry(71, "Fine Timing Measurement Initiator"),
            Map.entry(72, "FILS Capability"), Map.entry(73, "Extended Spectrum Management"),
            Map.entry(74, "Future Channel Guidance"), Map.entry(77, "TWT Requester"), Map.entry(78, "TWT Responder"),
            Map.entry(79, "OBSS Narrow Bandwidth RU in OFDMA Tolerance"),
            Map.entry(80, "Complete List of Nontransmitted BSSID Profiles"),
            Map.entry(81, "SAE Password Identifiers in Use"),
            Map.entry(82, "SAE Password Identifiers Used Exclusively"), Map.entry(84, "Beacon Protection Enabled")
    );

    private static final Map<Integer, String> CIPHER_SUITES = Map.ofEntries(
            Map.entry(0, "Group Cipher"), Map.entry(1, "WEP-40"), Map.entry(2, "TKIP"), Map.entry(4, "CCMP-128"),
            Map.entry(5, "WEP-104"), Map.entry(6, "BIP-CMAC-128"), Map.entry(8, "GCMP-128"), Map.entry(9, "GCMP-256"),
            Map.entry(10, "CCMP-256"), Map.entry(11, "BIP-GMAC-128"), Map.entry(12, "BIP-GMAC-256"),
            Map.entry(13, "BIP-CMAC-256")
    );

    private static final Map<Integer, String> KEY_MANAGEMENT_SUITES = Map.ofEntries(
            Map.entry(1, "802.1X"), Map.entry(2, "PSK"), Map.entry(3, "FT 802.1X"), Map.entry(4, "FT PSK"),
            Map.entry(5, "802.1X SHA-256"), Map.entry(6, "PSK SHA-256"), Map.entry(7, "TDLS"), Map.entry(8, "SAE"),
            Map.entry(9, "FT SAE"), Map.entry(10, "AP PeerKey"), Map.entry(11, "Suite B 802.1X SHA-256"),
            Map.entry(12, "Suite B 802.1X SHA-384"), Map.entry(13, "FT 802.1X SHA-384"), Map.entry(18, "OWE"),
            Map.entry(24, "SAE (Group-Dependent Hash)"), Map.entry(25, "FT SAE (Group-Dependent Hash)")
    );

    // A value that reads on its own. Null where only the fields or the bytes say something.
    @Nullable
    public static String summary(FingerprintParameter parameter, byte[] value) {
        if (parameter == FingerprintParameter.INFRASTRUCTURE_TYPE) {
            return switch (value.length == 1 ? value[0] : -1) {
                case 1 -> "Access Point";
                case 2 -> "Ad-Hoc";
                default -> "Invalid";
            };
        }

        if (parameter.isFlag()) {
            return value.length == 1 && value[0] != 0 ? "Yes" : "No";
        }

        if (parameter == FingerprintParameter.SUPPORTED_RATES || parameter == FingerprintParameter.EXTENDED_SUPPORTED_RATES) {
            List<String> rates = Lists.newArrayList();
            for (byte rate : value) {
                if (isRate(rate)) {
                    rates.add(rate(rate));
                }
            }

            if (rates.isEmpty()) {
                return value.length == 0 ? "None" : null;
            }

            return Joiner.on(", ").join(rates) + " Mbps";
        }

        return value.length == 0 ? "None" : null;
    }

    public static List<Field> fields(FingerprintParameter parameter, byte[] value) {
        return switch (parameter) {
            case SUPPORTED_RATES, EXTENDED_SUPPORTED_RATES -> rateFields(value);
            case HT_CAPABILITIES -> htCapabilities(value);
            case EXTENDED_CAPABILITIES -> extendedCapabilities(value);
            case SECURITY -> security(value);
            default -> List.of();
        };
    }

    /*
     * A rate is given in units of 500 kbit/s, with the top bit set if every client must support it. The highest
     * values with that bit set are no rates but BSS membership selectors.
     */
    private static boolean isSelector(byte rate) {
        return (rate & BASIC_RATE) != 0 && (rate & ~BASIC_RATE & 0xff) >= LOWEST_MEMBERSHIP_SELECTOR;
    }

    private static boolean isRate(byte rate) {
        return !isSelector(rate) && (rate & ~BASIC_RATE & 0xff) != 0;
    }

    private static String rate(byte rate) {
        return new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.ROOT)).format((rate & ~BASIC_RATE & 0xff) / 2.0);
    }

    private static List<Field> rateFields(byte[] value) {
        Map<String, String> fields = Maps.newLinkedHashMap();
        for (byte rate : value) {
            if (isSelector(rate)) {
                int selector = rate & ~BASIC_RATE & 0xff;
                String name = MEMBERSHIP_SELECTORS.get(selector);
                fields.putIfAbsent("BSS Membership Selector " + selector + (name == null ? "" : ": " + name), "Required");
            } else if (isRate(rate)) {
                // A rate that is listed twice counts as basic if one of the two is.
                fields.merge(rate(rate) + " Mbps", (rate & BASIC_RATE) != 0 ? "Basic" : "Supported",
                        (known, added) -> known.equals("Basic") ? known : added);
            }
        }

        return fields.entrySet().stream().map(field -> new Field(field.getKey(), field.getValue())).toList();
    }

    private static List<Field> htCapabilities(byte[] value) {
        List<Field> fields = Lists.newArrayList();
        fields.add(new Field("Length", bytes(value.length)));

        if (value.length != HT_CAPABILITIES_LENGTH) {
            return fields;
        }

        int info = (value[0] & 0xff) | (value[1] & 0xff) << 8;
        fields.add(flag("LDPC Coding", info, 0));
        fields.add(new Field("Supported Channel Width", bit(info, 1) ? "20 MHz and 40 MHz" : "20 MHz"));
        fields.add(new Field("SM Power Save", switch (info >> 2 & 0b11) {
            case 0 -> "Static";
            case 1 -> "Dynamic";
            case 3 -> "Disabled";
            default -> "Reserved";
        }));
        fields.add(flag("HT Greenfield", info, 4));
        fields.add(flag("Short Guard Interval for 20 MHz", info, 5));
        fields.add(flag("Short Guard Interval for 40 MHz", info, 6));
        fields.add(flag("Transmit STBC", info, 7));
        fields.add(new Field("Receive STBC", (info >> 8 & 0b11) == 0
                ? "No" : (info >> 8 & 0b11) + " spatial stream" + ((info >> 8 & 0b11) == 1 ? "" : "s")));
        fields.add(flag("HT Delayed Block Ack", info, 10));
        fields.add(new Field("Maximum A-MSDU Length", bit(info, 11) ? "7935 bytes" : "3839 bytes"));
        fields.add(flag("DSSS/CCK Mode in 40 MHz", info, 12));
        fields.add(flag("40 MHz Intolerant", info, 14));
        fields.add(flag("L-SIG TXOP Protection", info, 15));

        fields.add(new Field("Maximum A-MPDU Length Exponent", String.valueOf(value[2] & 0b11)));
        fields.add(new Field("Minimum MPDU Start Spacing", String.valueOf(value[2] >> 2 & 0b111)));

        int streams = 0;
        for (int i = 3; i < 7; i++) {
            streams += value[i] != 0 ? 1 : 0;
        }
        fields.add(new Field("Receive Spatial Streams", String.valueOf(streams)));
        fields.add(new Field("Supported MCS Set", HEX.encode(value, 3, 16)));
        fields.add(new Field("HT Extended Capabilities", HEX.encode(value, 19, 2)));
        fields.add(new Field("Transmit Beamforming Capabilities", HEX.encode(value, 21, 4)));
        fields.add(new Field("Antenna Selection Capabilities", HEX.encode(value, 25, 1)));

        return fields;
    }

    /*
     * Named bits are listed whether set or not. The others are mostly reserved and only named in one field if they
     * are set: an element can be 255 bytes of them.
     */
    private static List<Field> extendedCapabilities(byte[] value) {
        List<Field> fields = Lists.newArrayList();
        fields.add(new Field("Length", bytes(value.length)));

        List<String> unnamed = Lists.newArrayList();
        for (int i = 0; i < value.length * 8; i++) {
            boolean set = (value[i / 8] >> (i % 8) & 1) == 1;
            String name = EXTENDED_CAPABILITIES.get(i);

            if (name != null) {
                fields.add(new Field("Bit " + i + ": " + name, set ? "Set" : "Not set"));
            } else if (set) {
                unnamed.add(String.valueOf(i));
            }
        }

        if (!unnamed.isEmpty()) {
            int more = unnamed.size() - MAX_UNNAMED_BITS_LISTED;
            fields.add(new Field(UNNAMED_BITS, Joiner.on(", ").join(unnamed.stream().limit(MAX_UNNAMED_BITS_LISTED).toList())
                    + (more > 0 ? " and " + more + " more" : "")));
        }

        return fields;
    }

    /*
     * The security elements of a frame, each with its header as it was sent: RSN, WPA, the RSN extension, the RSN
     * overrides of the Wi-Fi Alliance and the mobility domain.
     */
    private static List<Field> security(byte[] value) {
        List<Field> fields = Lists.newArrayList();
        fields.add(new Field("Length", bytes(value.length)));

        int position = 0;
        while (value.length - position >= 2) {
            int number = value[position] & 0xff;
            int end = position + 2 + (value[position + 1] & 0xff);
            if (end > value.length) {
                break;
            }

            // A vendor element that holds its organization and type.
            boolean vendor = number == VENDOR_ELEMENT && end - position >= 6;

            if (number == RSN_ELEMENT) {
                securityElement(Arrays.copyOfRange(value, position + 2, end), "RSN: ", true, fields);
            } else if (vendor && startsWith(value, position + 2, WPA_OUI_AND_TYPE)) {
                securityElement(Arrays.copyOfRange(value, position + 6, end), "WPA: ", false, fields);
            } else if (vendor && startsWith(value, position + 2, RSN_OVERRIDE_OUI_AND_TYPE)) {
                securityElement(Arrays.copyOfRange(value, position + 6, end), "RSN Override: ", true, fields);
            } else if (vendor && startsWith(value, position + 2, RSN_OVERRIDE_2_OUI_AND_TYPE)) {
                securityElement(Arrays.copyOfRange(value, position + 6, end), "RSN Override 2: ", true, fields);
            } else if (vendor && startsWith(value, position + 2, RSNX_OVERRIDE_OUI_AND_TYPE)) {
                fields.add(new Field("RSN Extension Override", HEX.encode(value, position + 6, end - position - 6)));
            } else if (number == RSNX_ELEMENT) {
                fields.add(new Field("RSN Extension", HEX.encode(value, position + 2, end - position - 2)));
            } else if (number == MOBILITY_DOMAIN_ELEMENT) {
                fields.add(new Field("Mobility Domain", HEX.encode(value, position + 2, end - position - 2)));
            } else {
                break;
            }

            position = end;
        }

        if (position < value.length) {
            fields.add(new Field("Not Decoded", HEX.encode(value, position, value.length - position)));
        }

        return fields;
    }

    // Stops at the first field that does not fit and shows the rest of the element as it is.
    private static void securityElement(byte[] body, String prefix, boolean rsn, List<Field> fields) {
        int cursor = 0;

        if (body.length >= 2 && body[0] == 1 && body[1] == 0 && body.length >= 6) {
            cursor = 2;
            fields.add(new Field(prefix + "Group Cipher", suite(body, cursor, CIPHER_SUITES)));
            cursor += 4;

            int afterPairwise = suites(body, cursor, prefix + "Pairwise Ciphers", CIPHER_SUITES, fields);
            if (afterPairwise >= 0) {
                cursor = afterPairwise;

                int afterKeyManagement = suites(body, cursor, prefix + "Key Management", KEY_MANAGEMENT_SUITES, fields);
                if (afterKeyManagement >= 0) {
                    cursor = afterKeyManagement;

                    if (rsn && body.length - cursor >= 2) {
                        int capabilities = (body[cursor] & 0xff) | (body[cursor + 1] & 0xff) << 8;
                        fields.add(new Field(prefix + "Capabilities", HEX.encode(body, cursor, 2)));
                        fields.add(flag(prefix + "Management Frame Protection Required", capabilities, 6));
                        fields.add(flag(prefix + "Management Frame Protection Capable", capabilities, 7));
                        fields.add(flag(prefix + "Operating Channel Validation", capabilities, 14));
                        cursor += 2;
                    }
                }
            }
        }

        if (cursor < body.length) {
            fields.add(new Field(prefix + "Further Fields", HEX.encode(body, cursor, body.length - cursor)));
        }
    }

    // Returns the position after the list, or -1 if the list does not fit.
    private static int suites(byte[] value, int cursor, String name, Map<Integer, String> names, List<Field> fields) {
        if (value.length < cursor + 2) {
            return -1;
        }

        int count = (value[cursor] & 0xff) | (value[cursor + 1] & 0xff) << 8;
        cursor += 2;
        if (value.length < cursor + count * 4) {
            return -1;
        }

        List<String> suites = Lists.newArrayList();
        for (int i = 0; i < count; i++) {
            suites.add(suite(value, cursor + i * 4, names));
        }
        fields.add(new Field(name, suites.isEmpty() ? "None" : Joiner.on(", ").join(suites)));

        return cursor + count * 4;
    }

    private static String suite(byte[] value, int position, Map<Integer, String> names) {
        boolean standard = value[position] == 0x00 && value[position + 1] == 0x0f && value[position + 2] == (byte) 0xac;
        boolean microsoft = value[position] == 0x00 && value[position + 1] == 0x50 && value[position + 2] == (byte) 0xf2;
        String name = standard || microsoft ? names.get(value[position + 3] & 0xff) : null;

        return name != null ? name : HEX.encode(value, position, 3) + ":" + (value[position + 3] & 0xff);
    }

    private static boolean startsWith(byte[] value, int position, byte[] prefix) {
        return value.length - position >= prefix.length
                && Arrays.equals(value, position, position + prefix.length, prefix, 0, prefix.length);
    }

    private static boolean bit(int value, int bit) {
        return (value >> bit & 1) == 1;
    }

    private static Field flag(String name, int value, int bit) {
        return new Field(name, bit(value, bit) ? "Yes" : "No");
    }

    private static String bytes(int length) {
        return length + (length == 1 ? " byte" : " bytes");
    }

}
