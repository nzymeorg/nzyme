package app.nzyme.core.dot11.advertisements;

public record AdvertisementDetectionConfiguration(boolean multipleSsidsEnabled,
                                                  int multipleSsidsMinimumSsids,
                                                  boolean alertOnMultipleSsids,
                                                  boolean beaconSwarmEnabled,
                                                  int beaconSwarmMinimumNetworksOfOneFingerprint,
                                                  int beaconSwarmMinimumNetworks,
                                                  int beaconSwarmMinimumBssidsOfOneFingerprint,
                                                  boolean alertOnBeaconSwarm) { }
