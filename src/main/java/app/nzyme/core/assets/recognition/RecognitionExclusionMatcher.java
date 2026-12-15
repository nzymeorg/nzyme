package app.nzyme.core.assets.recognition;

import app.nzyme.core.assets.recognition.db.RecognitionExclusionEntry;
import app.nzyme.core.ethernet.CIDR;
import jakarta.annotation.Nullable;

import java.net.InetAddress;
import java.util.*;
import java.util.regex.Pattern;

public class RecognitionExclusionMatcher {

    public static final int MAX_TARGETS = 256;

    private static final Pattern MAC_PATTERN = Pattern.compile("^([0-9A-F]{2}:){5}[0-9A-F]{2}$");
    private static final Pattern OUI_PATTERN = Pattern.compile("^([0-9A-F]{2}:){2}[0-9A-F]{2}$");
    private static final Pattern TARGET_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}$");

    private final RecognitionExclusionEffect effect;
    @Nullable
    private final String mac;
    private final boolean macIsPrefix;
    @Nullable
    private final CIDR cidr;
    @Nullable
    private final UUID segment;
    private final Set<String> definitionIds;
    private final Set<String> categoryIds;

    private RecognitionExclusionMatcher(RecognitionExclusionEffect effect,
                                        @Nullable String mac,
                                        @Nullable CIDR cidr,
                                        @Nullable UUID segment,
                                        Set<String> definitionIds,
                                        Set<String> categoryIds) {
        this.effect = effect;
        this.mac = mac;
        this.macIsPrefix = mac != null && OUI_PATTERN.matcher(mac).matches();
        this.cidr = cidr;
        this.segment = segment;
        this.definitionIds = definitionIds;
        this.categoryIds = categoryIds;
    }

    public static RecognitionExclusionMatcher create(@Nullable String effect,
                                                     @Nullable String mac,
                                                     @Nullable String addressCidr,
                                                     @Nullable UUID segment,
                                                     @Nullable List<String> definitionIds,
                                                     @Nullable List<String> categoryIds) {
        RecognitionExclusionEffect parsedEffect;
        try {
            parsedEffect = RecognitionExclusionEffect.valueOf(effect == null ? "" : effect.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The effect must be RECOGNITION or ALERT.");
        }

        String normalizedMac = normalizeMac(mac);
        CIDR cidr = parseCidr(addressCidr);
        if (normalizedMac == null && cidr == null && segment == null) {
            throw new IllegalArgumentException("A MAC address, vendor prefix, network or segment is required.");
        }

        return new RecognitionExclusionMatcher(parsedEffect, normalizedMac, cidr, segment,
                new LinkedHashSet<>(normalizeTargets(definitionIds)), new LinkedHashSet<>(normalizeTargets(categoryIds)));
    }

    public static RecognitionExclusionMatcher create(RecognitionExclusionEntry entry) {
        return create(entry.effect(), entry.mac(), entry.addressCidr(), entry.segmentUuid(), entry.definitionIds(),
                entry.categoryIds());
    }

    public RecognitionExclusionEffect effect() {
        return effect;
    }

    @Nullable
    public String mac() {
        return mac;
    }

    public boolean macIsPrefix() {
        return macIsPrefix;
    }

    @Nullable
    public CIDR cidr() {
        return cidr;
    }

    @Nullable
    public UUID segment() {
        return segment;
    }

    public boolean needsAddresses() {
        return cidr != null || segment != null;
    }

    public boolean matchesAsset(@Nullable String assetMac, Collection<InetAddress> addresses, Set<UUID> segments) {
        if (mac != null) {
            if (assetMac == null) {
                return false;
            }

            String m = assetMac.trim().toUpperCase();
            if (macIsPrefix ? !m.startsWith(mac + ":") : !m.equals(mac)) {
                return false;
            }
        }

        if (cidr != null) {
            boolean inside = false;
            for (InetAddress address : addresses) {
                if (cidr.contains(address)) {
                    inside = true;
                    break;
                }
            }
            if (!inside) {
                return false;
            }
        }

        return segment == null || segments.contains(segment);
    }

    // No definitions and no categories stand for every definition. An ancestor in the list covers its descendants.
    public boolean appliesTo(String definitionId, String categoryId, Collection<String> ancestorIds) {
        if (definitionIds.isEmpty() && categoryIds.isEmpty()) {
            return true;
        }

        if (definitionIds.contains(definitionId) || categoryIds.contains(categoryId)) {
            return true;
        }

        for (String ancestor : ancestorIds) {
            if (definitionIds.contains(ancestor)) {
                return true;
            }
        }

        return false;
    }

    @Nullable
    public static String normalizeMac(@Nullable String s) {
        if (s == null || s.isBlank()) {
            return null;
        }

        String mac = s.trim().toUpperCase().replace("-", ":");
        if (!MAC_PATTERN.matcher(mac).matches() && !OUI_PATTERN.matcher(mac).matches()) {
            throw new IllegalArgumentException("[" + s.trim() + "] is not a valid MAC address like " +
                    "AA:BB:CC:DD:EE:FF or vendor prefix like AA:BB:CC.");
        }

        return mac;
    }

    @Nullable
    public static CIDR parseCidr(@Nullable String s) {
        if (s == null || s.isBlank()) {
            return null;
        }

        String trimmed = s.trim();
        try {
            return CIDR.parse(trimmed);
        } catch (IllegalArgumentException e) {
            String reason = e.getMessage() != null && e.getMessage().startsWith("Host bits set")
                    ? "has host bits set. Use the network address, like 10.0.0.0/8."
                    : "is not a valid IP address or CIDR network.";
            throw new IllegalArgumentException("Address [" + trimmed + "] " + reason);
        }
    }

    public static List<String> normalizeTargets(@Nullable List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }

        Set<String> result = new LinkedHashSet<>();
        for (String id : ids) {
            if (id == null || id.isBlank()) {
                continue;
            }

            String trimmed = id.trim();
            if (!TARGET_PATTERN.matcher(trimmed).matches()) {
                throw new IllegalArgumentException("[" + trimmed + "] is not an ID of a definition or category.");
            }
            result.add(trimmed);
        }

        if (result.size() > MAX_TARGETS) {
            throw new IllegalArgumentException("An exclusion can name at most " + MAX_TARGETS
                    + " definitions and categories each.");
        }

        return List.copyOf(result);
    }

}
