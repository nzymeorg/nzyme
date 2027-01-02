package app.nzyme.core.ethernet.tls;

import jakarta.annotation.Nullable;

import java.util.Arrays;
import java.util.Map;

public class PublicKeyCurve {

    public record Curve(String name, @Nullable Integer bits) {}

    private static final String EC_PUBLIC_KEY = "1.2.840.10045.2.1";

    private static final Map<String, Curve> EC_CURVES = Map.ofEntries(
            Map.entry("1.3.132.0.6", new Curve("secp112r1", 112)),
            Map.entry("1.3.132.0.7", new Curve("secp112r2", 112)),
            Map.entry("1.3.132.0.28", new Curve("secp128r1", 128)),
            Map.entry("1.3.132.0.29", new Curve("secp128r2", 128)),
            Map.entry("1.3.132.0.9", new Curve("secp160k1", 160)),
            Map.entry("1.3.132.0.8", new Curve("secp160r1", 160)),
            Map.entry("1.3.132.0.30", new Curve("secp160r2", 160)),
            Map.entry("1.3.132.0.31", new Curve("secp192k1", 192)),
            Map.entry("1.2.840.10045.3.1.1", new Curve("secp192r1", 192)),
            Map.entry("1.3.132.0.32", new Curve("secp224k1", 224)),
            Map.entry("1.3.132.0.33", new Curve("secp224r1", 224)),
            Map.entry("1.3.132.0.10", new Curve("secp256k1", 256)),
            Map.entry("1.2.840.10045.3.1.7", new Curve("secp256r1", 256)),
            Map.entry("1.3.132.0.34", new Curve("secp384r1", 384)),
            Map.entry("1.3.132.0.35", new Curve("secp521r1", 521)),
            Map.entry("1.3.132.0.4", new Curve("sect113r1", 113)),
            Map.entry("1.3.132.0.5", new Curve("sect113r2", 113)),
            Map.entry("1.3.132.0.22", new Curve("sect131r1", 131)),
            Map.entry("1.3.132.0.23", new Curve("sect131r2", 131)),
            Map.entry("1.3.132.0.1", new Curve("sect163k1", 163)),
            Map.entry("1.3.132.0.2", new Curve("sect163r1", 163)),
            Map.entry("1.3.132.0.15", new Curve("sect163r2", 163)),
            Map.entry("1.3.132.0.24", new Curve("sect193r1", 193)),
            Map.entry("1.3.132.0.25", new Curve("sect193r2", 193)),
            Map.entry("1.3.132.0.26", new Curve("sect233k1", 233)),
            Map.entry("1.3.132.0.27", new Curve("sect233r1", 233)),
            Map.entry("1.3.132.0.3", new Curve("sect239k1", 239)),
            Map.entry("1.3.132.0.16", new Curve("sect283k1", 283)),
            Map.entry("1.3.132.0.17", new Curve("sect283r1", 283)),
            Map.entry("1.3.132.0.36", new Curve("sect409k1", 409)),
            Map.entry("1.3.132.0.37", new Curve("sect409r1", 409)),
            Map.entry("1.3.132.0.38", new Curve("sect571k1", 571)),
            Map.entry("1.3.132.0.39", new Curve("sect571r1", 571)),
            Map.entry("1.3.36.3.3.2.8.1.1.1", new Curve("brainpoolP160r1", 160)),
            Map.entry("1.3.36.3.3.2.8.1.1.3", new Curve("brainpoolP192r1", 192)),
            Map.entry("1.3.36.3.3.2.8.1.1.5", new Curve("brainpoolP224r1", 224)),
            Map.entry("1.3.36.3.3.2.8.1.1.7", new Curve("brainpoolP256r1", 256)),
            Map.entry("1.3.36.3.3.2.8.1.1.9", new Curve("brainpoolP320r1", 320)),
            Map.entry("1.3.36.3.3.2.8.1.1.11", new Curve("brainpoolP384r1", 384)),
            Map.entry("1.3.36.3.3.2.8.1.1.13", new Curve("brainpoolP512r1", 512))
    );

    private static final Map<String, Curve> ALGORITHM_CURVES = Map.of(
            "1.3.101.110", new Curve("X25519", 256),
            "1.3.101.111", new Curve("X448", 448),
            "1.3.101.112", new Curve("Ed25519", 256),
            "1.3.101.113", new Curve("Ed448", 456)
    );

    private static final int TAG_SEQUENCE = 0x30;
    private static final int TAG_OID = 0x06;

    @Nullable
    public static Curve of(@Nullable byte[] subjectPublicKeyInfo) {
        if (subjectPublicKeyInfo == null) {
            return null;
        }

        try {
            byte[] algorithmIdentifier = firstElement(firstElement(subjectPublicKeyInfo, TAG_SEQUENCE).contents, TAG_SEQUENCE).contents;
            Element algorithm = firstElement(algorithmIdentifier, TAG_OID);
            String algorithmOid = oid(algorithm.contents);

            if (ALGORITHM_CURVES.containsKey(algorithmOid)) {
                return ALGORITHM_CURVES.get(algorithmOid);
            }

            if (!algorithmOid.equals(EC_PUBLIC_KEY)) {
                return null;
            }

            byte[] parameters = Arrays.copyOfRange(algorithmIdentifier, algorithm.size, algorithmIdentifier.length);
            String curveOid = oid(firstElement(parameters, TAG_OID).contents);

            return EC_CURVES.getOrDefault(curveOid, new Curve(curveOid, null));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private record Element(byte[] contents, int size) {}

    private static Element firstElement(byte[] der, int expectedTag) {
        if (der.length < 2 || (der[0] & 0xFF) != expectedTag) {
            throw new IllegalArgumentException("Unexpected element.");
        }

        int length = der[1] & 0xFF;
        int offset = 2;
        if (length > 0x80) {
            int lengthBytes = length & 0x7F;
            if (lengthBytes > 3 || offset + lengthBytes > der.length) {
                throw new IllegalArgumentException("Unexpected length.");
            }

            length = 0;
            for (int i = 0; i < lengthBytes; i++) {
                length = (length << 8) | (der[offset + i] & 0xFF);
            }
            offset += lengthBytes;
        } else if (length == 0x80) {
            throw new IllegalArgumentException("Indefinite length.");
        }

        if (offset + length > der.length) {
            throw new IllegalArgumentException("Element is cut off.");
        }

        return new Element(Arrays.copyOfRange(der, offset, offset + length), offset + length);
    }

    private static String oid(byte[] encoded) {
        if (encoded.length == 0 || encoded.length > 32 || (encoded[encoded.length - 1] & 0x80) != 0) {
            throw new IllegalArgumentException("Unexpected object identifier.");
        }

        StringBuilder oid = new StringBuilder();
        long arc = 0;
        boolean first = true;
        for (byte b : encoded) {
            if (arc > (Long.MAX_VALUE >> 7)) {
                throw new IllegalArgumentException("Object identifier is too large.");
            }

            arc = (arc << 7) | (b & 0x7F);
            if ((b & 0x80) != 0) {
                continue;
            }

            if (first) {
                long root = Math.min(arc / 40, 2);
                oid.append(root).append('.').append(arc - root * 40);
                first = false;
            } else {
                oid.append('.').append(arc);
            }
            arc = 0;
        }

        return oid.toString();
    }

}
