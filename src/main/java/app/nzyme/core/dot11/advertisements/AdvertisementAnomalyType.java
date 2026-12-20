package app.nzyme.core.dot11.advertisements;

public enum AdvertisementAnomalyType {

    MULTIPLE_SSIDS("Multiple SSIDs"),
    BEACON_SWARM("Beacon Swarm");

    private final String title;

    AdvertisementAnomalyType(String title) {
        this.title = title;
    }

    public String getTitle() {
        return title;
    }

}
