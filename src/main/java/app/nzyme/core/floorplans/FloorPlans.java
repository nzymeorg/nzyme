package app.nzyme.core.floorplans;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.floorplans.db.ConnectionEntry;
import app.nzyme.core.floorplans.db.FloorShapeEntry;
import app.nzyme.core.floorplans.db.InfrastructureEntry;
import app.nzyme.core.floorplans.db.TapAttachmentEntry;
import app.nzyme.core.floorplans.db.TenantLocationFloorEntry;
import app.nzyme.core.util.Tools;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import org.joda.time.DateTime;
import org.jdbi.v3.core.statement.PreparedBatch;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public class FloorPlans {

    public static final int MAXIMUM_FLOORS_PER_LOCATION = 250;
    public static final int MAXIMUM_SHAPES_PER_FLOOR = 500;
    public static final int MAXIMUM_POINTS_PER_SHAPE = 200;

    public static final int MAXIMUM_SHAPES_PER_LOCATION = 10_000;
    public static final int MAXIMUM_POINTS_PER_LOCATION = 100_000;

    public static final int MAXIMUM_PLACEMENTS_PER_TAP = 500;
    public static final int MAXIMUM_INFRASTRUCTURE_PER_LOCATION = 2000;
    public static final int MAXIMUM_CONNECTIONS_PER_LOCATION = 4000;
    public static final int MAXIMUM_NAME_LENGTH = 128;
    public static final double MAXIMUM_COORDINATE_METERS = 10_000;

    public static final float DEFAULT_CEILING_HEIGHT = 3.0f;
    public static final float DEFAULT_PATH_LOSS_EXPONENT = 3.0f;
    public static final float DEFAULT_OUTDOOR_PATH_LOSS_EXPONENT = 2.0f;

    public static final int MAXIMUM_TYPE_LABEL_LENGTH = 64;
    public static final int MAXIMUM_BSSIDS_PER_ACCESS_POINT = 64;

    private static final String BSSID_OF_TENANT_INDEX = "location_infrastructure_bssids_tenant_bssid_key";

    public enum ShapeKind {
        OUTLINE, ROOM, STAIRCASE, ELEVATOR, RISER, WALL, DOOR, OUTDOOR, STREET, PROPERTY_LINE, NEIGHBOR, LANDMARK;

        public boolean isSurroundings() {
            return this == STREET || this == NEIGHBOR || this == LANDMARK;
        }
    }

    public enum OutdoorType { YARD, PARKING_LOT, ROOF, BALCONY, TERRACE, OTHER }
    public enum RoomUse {
        PUBLIC_AREA, OFFICE, MEETING_ROOM, GUEST_ROOM, LIVING_SPACE, SERVER_ROOM, UTILITY_ROOM, CORRIDOR, STORAGE, OTHER
    }
    public enum LandmarkType { TREE, GATE, SIGN, OTHER }
    public enum InfrastructureType { SWITCH, ROUTER, FIREWALL, ISP_HANDOFF, ACCESS_POINT, OTHER }
    public enum AttachmentType { MIRROR_PORT, INLINE }

    public record Shape(String kind,
                        @Nullable String outdoorType,
                        @Nullable String name,
                        boolean closed,
                        @Nullable Float pathLossExponent,
                        List<double[]> points,
                        @Nullable String roomUse,
                        @Nullable String color,
                        @Nullable String landmarkType) {

        public Shape(String kind, @Nullable String outdoorType, @Nullable String name, boolean closed,
                     @Nullable Float pathLossExponent, List<double[]> points) {
            this(kind, outdoorType, name, closed, pathLossExponent, points, null, null, null);
        }

    }

    public record Bounds(double minX, double minY, double maxX, double maxY) { }

    private static final String ATTACHMENTS_OF_LOCATION = "SELECT a.* FROM location_tap_attachments a " +
            "LEFT JOIN location_infrastructure i ON i.uuid = a.infrastructure_id " +
            "LEFT JOIN location_floors f ON f.uuid = i.floor_id " +
            "LEFT JOIN location_connections c ON c.uuid = a.connection_id " +
            "WHERE (f.location_id = :location_id OR c.location_id = :location_id) ";

    private final NzymeNode nzyme;
    private final ObjectMapper om = JsonMapper.builder().build();

    public FloorPlans(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public List<TenantLocationFloorEntry> findFloors(UUID locationId) {
        return findFloors(locationId, MAXIMUM_FLOORS_PER_LOCATION, 0);
    }

    public List<TenantLocationFloorEntry> findFloors(UUID locationId, int limit, int offset) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM location_floors WHERE location_id = :location_id " +
                                "ORDER BY number ASC LIMIT :limit OFFSET :offset")
                        .bind("location_id", locationId)
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .mapTo(TenantLocationFloorEntry.class)
                        .list()
        );
    }

    public Optional<TenantLocationFloorEntry> findFloor(UUID locationId, UUID floorId) {
        return nzyme.getDatabase().withHandle(handle -> findFloor(handle, locationId, floorId));
    }

    private Optional<TenantLocationFloorEntry> findFloor(Handle handle, UUID locationId, UUID floorId) {
        return handle.createQuery("SELECT * FROM location_floors WHERE location_id = :location_id AND uuid = :uuid")
                .bind("location_id", locationId)
                .bind("uuid", floorId)
                .mapTo(TenantLocationFloorEntry.class)
                .findOne();
    }

    public long countFloors(UUID locationId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM location_floors WHERE location_id = :location_id")
                        .bind("location_id", locationId)
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<FloorShapeEntry> findShapesOfLocation(UUID locationId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT s.* FROM location_floor_shapes s " +
                                "JOIN location_floors f ON f.uuid = s.floor_id " +
                                "WHERE f.location_id = :location_id ORDER BY s.floor_id, s.position ASC")
                        .bind("location_id", locationId)
                        .mapTo(FloorShapeEntry.class)
                        .list()
        );
    }

    public List<FloorShapeEntry> findPlanShapesOfLocation(UUID locationId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT s.* FROM location_floor_shapes s " +
                                "JOIN location_floors f ON f.uuid = s.floor_id " +
                                "WHERE f.location_id = :location_id AND s.kind NOT IN (<surroundings>) " +
                                "ORDER BY s.floor_id, s.position ASC")
                        .bind("location_id", locationId)
                        .bindList("surroundings", Arrays.stream(ShapeKind.values())
                                .filter(ShapeKind::isSurroundings).map(Enum::name).collect(Collectors.toList()))
                        .mapTo(FloorShapeEntry.class)
                        .list()
        );
    }

    public Set<UUID> findFloorsWithLayout(UUID locationId) {
        List<UUID> floors = nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT f.uuid FROM location_floors f WHERE f.location_id = :location_id " +
                                "AND EXISTS (SELECT 1 FROM location_floor_shapes s WHERE s.floor_id = f.uuid)")
                        .bind("location_id", locationId)
                        .mapTo(UUID.class)
                        .list()
        );

        return Sets.newHashSet(floors);
    }

    public List<FloorShapeEntry> findShapesOfFloor(TenantLocationFloorEntry floor) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM location_floor_shapes WHERE floor_id = :floor_id " +
                                "ORDER BY position ASC")
                        .bind("floor_id", floor.layoutSourceId())
                        .mapTo(FloorShapeEntry.class)
                        .list()
        );
    }

    public List<InfrastructureEntry> findInfrastructure(UUID locationId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT i.* FROM location_infrastructure i " +
                                "JOIN location_floors f ON f.uuid = i.floor_id " +
                                "WHERE f.location_id = :location_id ORDER BY i.name ASC, i.id ASC")
                        .bind("location_id", locationId)
                        .mapTo(InfrastructureEntry.class)
                        .list()
        );
    }

    public Map<UUID, List<String>> findInfrastructureBssids(UUID locationId) {
        Map<UUID, List<String>> bssids = Maps.newHashMap();
        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT b.infrastructure_id, b.bssid FROM location_infrastructure_bssids b " +
                                "JOIN location_infrastructure i ON i.uuid = b.infrastructure_id " +
                                "JOIN location_floors f ON f.uuid = i.floor_id " +
                                "WHERE f.location_id = :location_id ORDER BY b.bssid ASC")
                        .bind("location_id", locationId)
                        .map((rs, ctx) -> bssids
                                .computeIfAbsent(UUID.fromString(rs.getString("infrastructure_id")), k -> Lists.newArrayList())
                                .add(rs.getString("bssid")))
                        .list()
        );

        return bssids;
    }

    public record PlacedAccessPoint(UUID id, UUID floorId, double x, double y, List<String> bssids) { }

    public List<PlacedAccessPoint> findPlacedAccessPointsWithBssids(UUID locationId) {
        Map<UUID, PlacedAccessPoint> accessPoints = Maps.newLinkedHashMap();
        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT i.uuid, i.floor_id, i.x, i.y, b.bssid FROM location_infrastructure_bssids b " +
                                "JOIN location_infrastructure i ON i.uuid = b.infrastructure_id " +
                                "JOIN location_floors f ON f.uuid = i.floor_id " +
                                "WHERE f.location_id = :location_id ORDER BY i.id ASC, b.bssid ASC")
                        .bind("location_id", locationId)
                        .map((rs, ctx) -> Map.entry(
                                new PlacedAccessPoint(UUID.fromString(rs.getString("uuid")),
                                        UUID.fromString(rs.getString("floor_id")), rs.getDouble("x"),
                                        rs.getDouble("y"), Lists.newArrayList()),
                                rs.getString("bssid")))
                        .forEach(row -> accessPoints.computeIfAbsent(row.getKey().id(), k -> row.getKey())
                                .bssids().add(row.getValue())));

        return Lists.newArrayList(accessPoints.values());
    }

    public record AccessPointOfBssid(String bssid,
                                     UUID infrastructureId,
                                     String name,
                                     UUID floorId,
                                     long floorNumber,
                                     @Nullable String floorName,
                                     UUID locationId,
                                     String locationName,
                                     double x,
                                     double y) { }

    public Map<String, AccessPointOfBssid> findAccessPointsOfBssids(UUID organizationId,
                                                                    UUID tenantId,
                                                                    Collection<String> bssids) {
        return nzyme.getDatabase().withHandle(handle ->
                findAccessPointsOfBssids(handle, organizationId, tenantId, bssids));
    }

    private static Map<String, AccessPointOfBssid> findAccessPointsOfBssids(Handle handle,
                                                                            UUID organizationId,
                                                                            UUID tenantId,
                                                                            Collection<String> bssids) {
        Map<String, AccessPointOfBssid> accessPoints = Maps.newHashMap();
        if (bssids.isEmpty()) {
            return accessPoints;
        }

        handle.createQuery("SELECT b.bssid, i.uuid AS infrastructure_id, i.name, f.uuid AS floor_id, " +
                        "f.number AS floor_number, f.name AS floor_name, l.uuid AS location_id, " +
                        "l.name AS location_name, i.x, i.y FROM location_infrastructure_bssids b " +
                        "JOIN location_infrastructure i ON i.uuid = b.infrastructure_id " +
                        "JOIN location_floors f ON f.uuid = i.floor_id " +
                        "JOIN auth_tenants_locations l ON l.uuid = f.location_id " +
                        "WHERE b.organization_id = :organization_id AND b.tenant_id = :tenant_id " +
                        "AND b.bssid = ANY(:bssids)")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("bssids", bssids.toArray(new String[0]))
                .map((rs, ctx) -> new AccessPointOfBssid(
                        rs.getString("bssid"),
                        UUID.fromString(rs.getString("infrastructure_id")),
                        rs.getString("name"),
                        UUID.fromString(rs.getString("floor_id")),
                        rs.getLong("floor_number"),
                        rs.getString("floor_name"),
                        UUID.fromString(rs.getString("location_id")),
                        rs.getString("location_name"),
                        rs.getDouble("x"),
                        rs.getDouble("y")
                ))
                .forEach(accessPoint -> accessPoints.put(accessPoint.bssid(), accessPoint));

        return accessPoints;
    }

    public List<ConnectionEntry> findConnections(UUID locationId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM location_connections WHERE location_id = :location_id " +
                                "ORDER BY id ASC")
                        .bind("location_id", locationId)
                        .mapTo(ConnectionEntry.class)
                        .list()
        );
    }

    public List<TapAttachmentEntry> findTapAttachments(UUID locationId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery(ATTACHMENTS_OF_LOCATION)
                        .bind("location_id", locationId)
                        .mapTo(TapAttachmentEntry.class)
                        .list()
        );
    }

    public record FloorState(UUID id,
                             long number,
                             @Nullable String name,
                             float ceilingHeight,
                             float pathLossExponent,
                             @Nullable UUID layoutFloorId,
                             List<Shape> shapes) { }

    public record InfrastructureState(UUID id, UUID floorId, String type, @Nullable String typeLabel, String name,
                                      @Nullable String macAddress, double x, double y, List<String> bssids) {

        public InfrastructureState(UUID id, UUID floorId, String type, @Nullable String typeLabel, String name,
                                   @Nullable String macAddress, double x, double y) {
            this(id, floorId, type, typeLabel, name, macAddress, x, y, List.of());
        }

    }

    public record ConnectionState(UUID id, UUID infrastructureAId, UUID infrastructureBId, @Nullable Integer speedMbps) { }

    public record TapState(UUID uuid,
                           @Nullable UUID floorId,
                           @Nullable Double x,
                           @Nullable Double y,
                           @Nullable AttachmentType attachmentType,
                           @Nullable UUID infrastructureId,
                           @Nullable UUID connectionId) { }

    // North is the direction of north on the floor plans, in degrees clockwise from their upper edge.
    public record BuildingState(@Nullable Float north,
                                List<FloorState> floors,
                                List<InfrastructureState> infrastructure,
                                List<ConnectionState> connections,
                                List<TapState> taps) { }

    public static class BuildingChangedException extends RuntimeException { }

    public long findBuildingRevision(UUID locationId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT building_revision FROM auth_tenants_locations WHERE uuid = :uuid")
                        .bind("uuid", locationId)
                        .mapTo(Long.class)
                        .one()
        );
    }

    @Nullable
    public Float findBuildingNorth(UUID locationId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT building_north FROM auth_tenants_locations WHERE uuid = :uuid")
                        .bind("uuid", locationId)
                        .mapTo(Float.class)
                        .findOne()
                        .orElse(null)
        );
    }

    // Replaces the building of the location: what is not passed is deleted. Only the passed taps are touched.
    public void saveBuilding(UUID locationId, long revision, BuildingState state) {
        BuildingState building = validateBuilding(state);

        try {
            saveValidBuilding(locationId, revision, building);
        } catch (RuntimeException e) {
            // Two saves at different locations can pass the check for the same BSSID. The index refuses the second.
            if (violatesBssidOfTenant(e)) {
                throw new IllegalArgumentException("A BSSID was assigned to an access point of another location in "
                        + "the meantime.");
            }

            throw e;
        }
    }

    private static boolean violatesBssidOfTenant(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            for (Throwable sql = cause; sql instanceof SQLException; sql = ((SQLException) sql).getNextException()) {
                if (sql.getMessage() != null && sql.getMessage().contains(BSSID_OF_TENANT_INDEX)) {
                    return true;
                }
            }
        }

        return false;
    }

    private void saveValidBuilding(UUID locationId, long revision, BuildingState building) {
        nzyme.getDatabase().useTransaction(handle -> {
            Map<String, Object> location = handle.createQuery("SELECT building_revision, organization_id, " +
                            "tenant_id FROM auth_tenants_locations WHERE uuid = :uuid FOR UPDATE")
                    .bind("uuid", locationId)
                    .mapToMap()
                    .one();
            if ((Long) location.get("building_revision") != revision) {
                throw new BuildingChangedException();
            }

            Set<UUID> existingFloors = Sets.newHashSet(handle.createQuery("SELECT uuid FROM location_floors " +
                            "WHERE location_id = :location_id")
                    .bind("location_id", locationId)
                    .mapTo(UUID.class)
                    .list());
            Set<UUID> existingDevices = Sets.newHashSet(handle.createQuery("SELECT i.uuid " +
                            "FROM location_infrastructure i JOIN location_floors f ON f.uuid = i.floor_id " +
                            "WHERE f.location_id = :location_id")
                    .bind("location_id", locationId)
                    .mapTo(UUID.class)
                    .list());
            Set<UUID> existingConnections = Sets.newHashSet(handle.createQuery("SELECT uuid " +
                            "FROM location_connections WHERE location_id = :location_id")
                    .bind("location_id", locationId)
                    .mapTo(UUID.class)
                    .list());

            Map<UUID, FloorState> floors = Maps.newLinkedHashMap();
            building.floors().forEach(floor -> floors.put(floor.id(), floor));
            Map<UUID, InfrastructureState> devices = Maps.newLinkedHashMap();
            building.infrastructure().forEach(device -> devices.put(device.id(), device));
            Map<UUID, ConnectionState> connections = Maps.newLinkedHashMap();
            building.connections().forEach(connection -> connections.put(connection.id(), connection));

            // An ID that is new here must be new everywhere: it could be the one of something at another location.
            rejectUsedIds(handle, "location_floors", Sets.difference(floors.keySet(), existingFloors));
            rejectUsedIds(handle, "location_infrastructure", Sets.difference(devices.keySet(), existingDevices));
            rejectUsedIds(handle, "location_connections", Sets.difference(connections.keySet(), existingConnections));

            /*
             * Numbers are moved out of the way first because the unique index on the number is checked per row. Removed
             * floors are deleted last: until then nothing that moves to another floor goes with them.
             */
            handle.createUpdate("UPDATE location_floors SET layout_floor_id = NULL, number = number + 1000000 " +
                            "WHERE location_id = :location_id")
                    .bind("location_id", locationId)
                    .execute();

            PreparedBatch updatedFloors = handle.prepareBatch("UPDATE location_floors SET number = :number, " +
                    "name = :name, ceiling_height = :ceiling_height, path_loss_exponent = :path_loss_exponent, " +
                    "updated_at = NOW() WHERE uuid = :uuid AND location_id = :location_id");
            PreparedBatch createdFloors = handle.prepareBatch("INSERT INTO location_floors(uuid, location_id, " +
                    "number, name, ceiling_height, path_loss_exponent, created_at, updated_at) VALUES(:uuid, " +
                    ":location_id, :number, :name, :ceiling_height, :path_loss_exponent, NOW(), NOW())");
            PreparedBatch layoutSources = handle.prepareBatch("UPDATE location_floors " +
                    "SET layout_floor_id = :layout_floor_id WHERE uuid = :uuid AND location_id = :location_id");
            PreparedBatch shapes = handle.prepareBatch("INSERT INTO location_floor_shapes(uuid, floor_id, kind, " +
                    "outdoor_type, name, closed, path_loss_exponent, points, position, room_use, color, " +
                    "landmark_type) VALUES(:uuid, :floor_id, :kind, :outdoor_type, :name, :closed, " +
                    ":path_loss_exponent, :points::jsonb, :position, :room_use, :color, :landmark_type)");
            for (FloorState floor : floors.values()) {
                (existingFloors.contains(floor.id()) ? updatedFloors : createdFloors)
                        .bind("uuid", floor.id())
                        .bind("location_id", locationId)
                        .bind("number", floor.number())
                        .bind("name", floor.name())
                        .bind("ceiling_height", floor.ceilingHeight())
                        .bind("path_loss_exponent", floor.pathLossExponent())
                        .add();

                if (floor.layoutFloorId() != null) {
                    layoutSources.bind("layout_floor_id", floor.layoutFloorId())
                            .bind("uuid", floor.id())
                            .bind("location_id", locationId)
                            .add();
                }

                int position = 0;
                for (Shape shape : floor.shapes()) {
                    shapes.bind("uuid", UUID.randomUUID())
                            .bind("floor_id", floor.id())
                            .bind("kind", shape.kind())
                            .bind("outdoor_type", shape.outdoorType())
                            .bind("name", shape.name())
                            .bind("closed", shape.closed())
                            .bind("path_loss_exponent", shape.pathLossExponent())
                            .bind("points", om.writeValueAsString(shape.points()))
                            .bind("position", position++)
                            .bind("room_use", shape.roomUse())
                            .bind("color", shape.color())
                            .bind("landmark_type", shape.landmarkType())
                            .add();
                }
            }
            execute(updatedFloors);
            execute(createdFloors);
            execute(layoutSources);

            handle.createUpdate("DELETE FROM location_floor_shapes WHERE floor_id IN " +
                            "(SELECT uuid FROM location_floors WHERE location_id = :location_id)")
                    .bind("location_id", locationId)
                    .execute();
            execute(shapes);

            PreparedBatch updatedDevices = handle.prepareBatch("UPDATE location_infrastructure " +
                    "SET floor_id = :floor_id, device_type = :device_type, type_label = :type_label, " +
                    "name = :name, mac_address = :mac_address, x = :x, y = :y, updated_at = NOW() " +
                    "WHERE uuid = :uuid");
            PreparedBatch createdDevices = handle.prepareBatch("INSERT INTO location_infrastructure(uuid, " +
                    "floor_id, device_type, type_label, name, mac_address, x, y, created_at, updated_at) " +
                    "VALUES(:uuid, :floor_id, :device_type, :type_label, :name, :mac_address, :x, :y, NOW(), NOW())");
            for (InfrastructureState device : devices.values()) {
                (existingDevices.contains(device.id()) ? updatedDevices : createdDevices)
                        .bind("uuid", device.id())
                        .bind("floor_id", device.floorId())
                        .bind("device_type", device.type())
                        .bind("type_label", device.typeLabel())
                        .bind("name", device.name())
                        .bind("mac_address", device.macAddress())
                        .bind("x", device.x())
                        .bind("y", device.y())
                        .add();
            }
            execute(updatedDevices);
            execute(createdDevices);

            // Removed connections go before the devices they may be the last users of.
            deleteByIds(handle, "location_connections", Sets.difference(existingConnections, connections.keySet()));

            PreparedBatch updatedConnections = handle.prepareBatch("UPDATE location_connections " +
                    "SET infrastructure_a_id = :a, infrastructure_b_id = :b, speed_mbps = :speed_mbps, " +
                    "updated_at = NOW() WHERE uuid = :uuid");
            PreparedBatch createdConnections = handle.prepareBatch("INSERT INTO location_connections(uuid, " +
                    "location_id, infrastructure_a_id, infrastructure_b_id, speed_mbps, created_at, updated_at) " +
                    "VALUES(:uuid, :location_id, :a, :b, :speed_mbps, NOW(), NOW())");
            for (ConnectionState connection : connections.values()) {
                if (existingConnections.contains(connection.id())) {
                    updatedConnections.bind("uuid", connection.id());
                } else {
                    createdConnections.bind("uuid", connection.id()).bind("location_id", locationId);
                }

                (existingConnections.contains(connection.id()) ? updatedConnections : createdConnections)
                        .bind("a", connection.infrastructureAId())
                        .bind("b", connection.infrastructureBId())
                        .bind("speed_mbps", connection.speedMbps())
                        .add();
            }
            execute(updatedConnections);
            execute(createdConnections);

            deleteByIds(handle, "location_infrastructure", Sets.difference(existingDevices, devices.keySet()));

            saveBssids(handle, locationId, (UUID) location.get("organization_id"), (UUID) location.get("tenant_id"),
                    devices.values());

            saveTaps(handle, locationId, building, floors, devices, connections);

            Set<UUID> removedFloors = Sets.difference(existingFloors, floors.keySet());
            if (!removedFloors.isEmpty()) {
                handle.createUpdate("UPDATE taps SET floor_uuid = NULL, floor_x = NULL, floor_y = NULL " +
                                "WHERE floor_uuid IN (<floors>)")
                        .bindList("floors", Lists.newArrayList(removedFloors))
                        .execute();
                deleteByIds(handle, "location_floors", removedFloors);
            }

            recordTapPlacements(handle);

            handle.createUpdate("UPDATE auth_tenants_locations SET building_revision = building_revision + 1, " +
                            "building_north = :north WHERE uuid = :uuid")
                    .bind("north", building.north())
                    .bind("uuid", locationId)
                    .execute();
        });
    }

    private void saveBssids(Handle handle,
                            UUID locationId,
                            UUID organizationId,
                            UUID tenantId,
                            Collection<InfrastructureState> devices) {
        handle.createUpdate("DELETE FROM location_infrastructure_bssids WHERE infrastructure_id IN (" +
                        "SELECT i.uuid FROM location_infrastructure i JOIN location_floors f ON f.uuid = i.floor_id " +
                        "WHERE f.location_id = :location_id)")
                .bind("location_id", locationId)
                .execute();

        List<String> all = devices.stream().flatMap(device -> device.bssids().stream()).collect(Collectors.toList());

        findAccessPointsOfBssids(handle, organizationId, tenantId, all).values().stream().findFirst()
                .ifPresent(taken -> {
                    throw new IllegalArgumentException("The BSSID " + taken.bssid() + " is assigned to the access "
                            + "point \"" + taken.name() + "\" of the location \"" + taken.locationName() + "\".");
                });

        PreparedBatch bssids = handle.prepareBatch("INSERT INTO location_infrastructure_bssids(infrastructure_id, " +
                "organization_id, tenant_id, bssid) VALUES(:infrastructure_id, :organization_id, :tenant_id, :bssid)");
        for (InfrastructureState device : devices) {
            for (String bssid : device.bssids()) {
                bssids.bind("infrastructure_id", device.id())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("bssid", bssid)
                        .add();
            }
        }
        execute(bssids);
    }

    private void saveTaps(Handle handle,
                          UUID locationId,
                          BuildingState building,
                          Map<UUID, FloorState> floors,
                          Map<UUID, InfrastructureState> devices,
                          Map<UUID, ConnectionState> connections) {
        if (building.taps().isEmpty()) {
            return;
        }

        Map<UUID, Map<String, Object>> stored = Maps.newHashMap();
        handle.createQuery("SELECT uuid, location_uuid, floor_uuid, floor_x, floor_y FROM taps WHERE uuid IN (<taps>)")
                .bindList("taps", building.taps().stream().map(TapState::uuid).collect(Collectors.toList()))
                .mapToMap()
                .forEach(row -> stored.put((UUID) row.get("uuid"), row));

        Map<UUID, TapAttachmentEntry> attachments = Maps.newHashMap();
        handle.createQuery(ATTACHMENTS_OF_LOCATION)
                .bind("location_id", locationId)
                .mapTo(TapAttachmentEntry.class)
                .forEach(attachment -> attachments.put(attachment.tapUuid(), attachment));

        for (TapState tap : building.taps()) {
            Map<String, Object> row = stored.get(tap.uuid());
            if (row == null) {
                continue;
            }

            boolean here = locationId.equals(row.get("location_uuid"));
            boolean storedPosition = here && row.get("floor_x") != null && row.get("floor_y") != null;
            boolean samePosition = tap.floorId() == null
                    ? !storedPosition
                    : storedPosition && tap.floorId().equals(row.get("floor_uuid"))
                    && tap.x().equals(row.get("floor_x")) && tap.y().equals(row.get("floor_y"));

            TapAttachmentEntry attachment = attachments.get(tap.uuid());
            boolean sameAttachment = tap.attachmentType() == null
                    ? attachment == null
                    : attachment != null && tap.attachmentType().name().equals(attachment.attachmentType())
                    && Objects.equals(tap.infrastructureId(), attachment.infrastructureId())
                    && Objects.equals(tap.connectionId(), attachment.connectionId());

            if (samePosition && sameAttachment) {
                continue;
            }

            boolean placed = tap.floorId() != null || tap.attachmentType() != null;
            if (!placed && !here) {
                continue;
            }

            handle.createUpdate("DELETE FROM location_tap_attachments WHERE tap_uuid = :tap_uuid")
                    .bind("tap_uuid", tap.uuid())
                    .execute();

            UUID floorId = tap.floorId();
            if (tap.attachmentType() != null) {
                handle.createUpdate("INSERT INTO location_tap_attachments(uuid, tap_uuid, attachment_type, " +
                                "infrastructure_id, connection_id, created_at) VALUES(:uuid, :tap_uuid, " +
                                ":attachment_type, :infrastructure_id, :connection_id, NOW())")
                        .bind("uuid", UUID.randomUUID())
                        .bind("tap_uuid", tap.uuid())
                        .bind("attachment_type", tap.attachmentType().name())
                        .bind("infrastructure_id", tap.infrastructureId())
                        .bind("connection_id", tap.connectionId())
                        .execute();

                if (floorId == null) {
                    UUID deviceId = tap.infrastructureId() != null
                            ? tap.infrastructureId() : connections.get(tap.connectionId()).infrastructureAId();
                    floorId = devices.get(deviceId).floorId();
                }
            }

            handle.createUpdate("UPDATE taps SET location_uuid = :location_id, floor_uuid = :floor_id, " +
                            "floor_x = :x, floor_y = :y, updated_at = NOW() WHERE uuid = :uuid")
                    .bind("location_id", placed ? locationId : (UUID) row.get("location_uuid"))
                    .bind("floor_id", floorId)
                    .bind("x", tap.x())
                    .bind("y", tap.y())
                    .bind("uuid", tap.uuid())
                    .execute();
        }
    }

    public record TapPlacement(UUID tapUuid, UUID floorId, double x, double y, DateTime placedAt,
                               @Nullable DateTime replacedAt) { }

    /*
     * To be called after anything that changes where taps are. When a tap was put up is not known, so the first
     * position it is given counts for all it recorded before.
     */
    public void recordTapPlacements(Handle handle) {
        // The time of the statement, not of the transaction: a save that started earlier can write later.
        List<UUID> moved = handle.createQuery("INSERT INTO tap_placements(tap_uuid, floor_uuid, x, y, placed_at) " +
                        "SELECT t.uuid, c.floor_uuid, c.x, c.y, " +
                        "CASE WHEN l.id IS NULL THEN t.created_at ELSE CLOCK_TIMESTAMP() END " +
                        "FROM taps t " +
                        "LEFT JOIN location_floors f ON f.uuid = t.floor_uuid AND t.deleted = false " +
                        "AND t.floor_x IS NOT NULL AND t.floor_y IS NOT NULL " +
                        "CROSS JOIN LATERAL (SELECT f.uuid AS floor_uuid, " +
                        "CASE WHEN f.uuid IS NULL THEN NULL ELSE t.floor_x END AS x, " +
                        "CASE WHEN f.uuid IS NULL THEN NULL ELSE t.floor_y END AS y) c " +
                        "LEFT JOIN LATERAL (SELECT p.id, p.floor_uuid, " +
                        "CASE WHEN p.floor_uuid IS NULL THEN NULL ELSE p.x END AS x, " +
                        "CASE WHEN p.floor_uuid IS NULL THEN NULL ELSE p.y END AS y FROM tap_placements p " +
                        "WHERE p.tap_uuid = t.uuid ORDER BY p.placed_at DESC, p.id DESC LIMIT 1) l ON TRUE " +
                        "WHERE (c.floor_uuid IS NOT NULL OR l.floor_uuid IS NOT NULL) " +
                        "AND (c.floor_uuid IS DISTINCT FROM l.floor_uuid OR c.x IS DISTINCT FROM l.x " +
                        "OR c.y IS DISTINCT FROM l.y) RETURNING tap_uuid")
                .mapTo(UUID.class)
                .list();

        if (!moved.isEmpty()) {
            handle.createUpdate("DELETE FROM tap_placements WHERE id IN (SELECT id FROM (SELECT id, ROW_NUMBER() " +
                            "OVER (PARTITION BY tap_uuid ORDER BY placed_at DESC, id DESC) AS position " +
                            "FROM tap_placements WHERE tap_uuid IN (<taps>)) ranked WHERE position > :maximum)")
                    .bindList("taps", moved)
                    .bind("maximum", MAXIMUM_PLACEMENTS_PER_TAP)
                    .execute();
        }
    }

    public Optional<UUID> findLocationOfTapSince(UUID tapUuid, DateTime since) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT f.location_id FROM (SELECT p.floor_uuid, p.x, p.placed_at, " +
                                "LEAD(p.placed_at) OVER (ORDER BY p.placed_at, p.id) AS replaced_at " +
                                "FROM tap_placements p WHERE p.tap_uuid = :tap_uuid) placements " +
                                "JOIN location_floors f ON f.uuid = placements.floor_uuid " +
                                "WHERE placements.x IS NOT NULL " +
                                "AND (placements.replaced_at IS NULL OR placements.replaced_at > :since) " +
                                "ORDER BY placements.placed_at DESC LIMIT 1")
                        .bind("tap_uuid", tapUuid)
                        .bind("since", since)
                        .mapTo(UUID.class)
                        .findOne()
        );
    }

    public List<TapPlacement> findTapPlacements(Collection<UUID> floors, Collection<UUID> taps, DateTime since) {
        if (floors.isEmpty() || taps.isEmpty()) {
            return List.of();
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM (SELECT p.tap_uuid, p.floor_uuid, p.x, p.y, p.placed_at, " +
                                "LEAD(p.placed_at) OVER (PARTITION BY p.tap_uuid ORDER BY p.placed_at, p.id) " +
                                "AS replaced_at FROM tap_placements p WHERE p.tap_uuid IN (<taps>)) placements " +
                                "WHERE floor_uuid IN (<floors>) AND x IS NOT NULL AND y IS NOT NULL " +
                                "AND (replaced_at IS NULL OR replaced_at > :since) ORDER BY tap_uuid, placed_at")
                        .bindList("taps", Lists.newArrayList(taps))
                        .bindList("floors", Lists.newArrayList(floors))
                        .bind("since", since)
                        .map((rs, ctx) -> new TapPlacement(
                                rs.getObject("tap_uuid", UUID.class),
                                rs.getObject("floor_uuid", UUID.class),
                                rs.getDouble("x"),
                                rs.getDouble("y"),
                                new DateTime(rs.getTimestamp("placed_at")),
                                rs.getTimestamp("replaced_at") == null ? null : new DateTime(rs.getTimestamp("replaced_at"))
                        ))
                        .list()
        );
    }

    private static void execute(PreparedBatch batch) {
        if (batch.size() > 0) {
            batch.execute();
        }
    }

    private static void rejectUsedIds(Handle handle, String table, Set<UUID> ids) {
        if (ids.isEmpty()) {
            return;
        }

        long used = handle.createQuery("SELECT COUNT(*) FROM " + table + " WHERE uuid IN (<ids>)")
                .bindList("ids", Lists.newArrayList(ids))
                .mapTo(Long.class)
                .one();
        if (used > 0) {
            throw new IllegalArgumentException("The ID of a new floor, device or connection is already in use.");
        }
    }

    private static void deleteByIds(Handle handle, String table, Set<UUID> ids) {
        if (ids.isEmpty()) {
            return;
        }

        handle.createUpdate("DELETE FROM " + table + " WHERE uuid IN (<ids>)")
                .bindList("ids", Lists.newArrayList(ids))
                .execute();
    }

    public static BuildingState validateBuilding(BuildingState building) {
        if (building.floors().size() > MAXIMUM_FLOORS_PER_LOCATION) {
            throw new IllegalArgumentException("A location can have up to " + MAXIMUM_FLOORS_PER_LOCATION + " floors.");
        }

        if (building.infrastructure().size() > MAXIMUM_INFRASTRUCTURE_PER_LOCATION) {
            throw new IllegalArgumentException("A location can have up to "
                    + MAXIMUM_INFRASTRUCTURE_PER_LOCATION + " infrastructure devices.");
        }

        if (building.connections().size() > MAXIMUM_CONNECTIONS_PER_LOCATION) {
            throw new IllegalArgumentException("A location can have up to "
                    + MAXIMUM_CONNECTIONS_PER_LOCATION + " connections.");
        }

        Map<UUID, FloorState> floors = Maps.newHashMap();
        Set<Long> numbers = Sets.newHashSet();
        for (FloorState floor : building.floors()) {
            if (floor.id() == null || floors.put(floor.id(), floor) != null) {
                throw new IllegalArgumentException("Every floor needs an ID of its own.");
            }

            if (!numbers.add(floor.number())) {
                throw new IllegalArgumentException("The floor number " + floor.number() + " is used more than once.");
            }
        }

        List<FloorState> validatedFloors = Lists.newArrayList();
        int shapeCount = 0, pointCount = 0;
        for (FloorState floor : building.floors()) {
            List<Shape> shapes = List.of();
            if (floor.layoutFloorId() == null) {
                shapes = validateLayout(floor.shapes() == null ? List.of() : floor.shapes());
                shapeCount += shapes.size();
                for (Shape shape : shapes) {
                    pointCount += shape.points().size();
                }

                if (shapeCount > MAXIMUM_SHAPES_PER_LOCATION) {
                    throw new IllegalArgumentException("A location can have up to " + MAXIMUM_SHAPES_PER_LOCATION
                            + " shapes on all of its floors together.");
                }

                if (pointCount > MAXIMUM_POINTS_PER_LOCATION) {
                    throw new IllegalArgumentException("A location can have up to " + MAXIMUM_POINTS_PER_LOCATION
                            + " corners in the shapes of all of its floors together.");
                }
            } else {
                FloorState source = floors.get(floor.layoutFloorId());
                if (source == null || source.layoutFloorId() != null) {
                    throw new IllegalArgumentException("A floor can only be drawn with the layout of a floor of this "
                            + "location that has a layout of its own.");
                }
            }

            validatedFloors.add(new FloorState(floor.id(), floor.number(), floor.name(), floor.ceilingHeight(),
                    floor.pathLossExponent(), floor.layoutFloorId(), shapes));
        }

        Map<UUID, InfrastructureState> devices = Maps.newHashMap();
        Set<String> bssids = Sets.newHashSet();
        for (InfrastructureState device : building.infrastructure()) {
            if (device.id() == null || devices.put(device.id(), device) != null) {
                throw new IllegalArgumentException("Every infrastructure device needs an ID of its own.");
            }

            if (device.floorId() == null || !floors.containsKey(device.floorId())) {
                throw new IllegalArgumentException("The floor of an infrastructure device is not part of this location.");
            }

            for (String bssid : device.bssids()) {
                if (!bssids.add(bssid)) {
                    throw new IllegalArgumentException("The BSSID " + bssid + " is assigned more than once.");
                }
            }
        }

        Map<UUID, ConnectionState> connections = Maps.newHashMap();
        Set<String> pairs = Sets.newHashSet();
        for (ConnectionState connection : building.connections()) {
            if (connection.id() == null || connections.put(connection.id(), connection) != null) {
                throw new IllegalArgumentException("Every connection needs an ID of its own.");
            }

            UUID a = connection.infrastructureAId(), b = connection.infrastructureBId();
            if (a == null || b == null || !devices.containsKey(a) || !devices.containsKey(b)) {
                throw new IllegalArgumentException("A connection needs two infrastructure devices of this location.");
            }

            if (a.equals(b)) {
                throw new IllegalArgumentException("A device cannot be connected to itself.");
            }

            if (!pairs.add(a.compareTo(b) < 0 ? a + ":" + b : b + ":" + a)) {
                throw new IllegalArgumentException("Two devices can only be connected once.");
            }
        }

        Set<UUID> taps = Sets.newHashSet();
        for (TapState tap : building.taps()) {
            if (tap.uuid() == null || !taps.add(tap.uuid())) {
                throw new IllegalArgumentException("Every tap can only be listed once.");
            }

            if (tap.floorId() == null ? (tap.x() != null || tap.y() != null)
                    : (!floors.containsKey(tap.floorId()) || tap.x() == null || tap.y() == null)) {
                throw new IllegalArgumentException("The position of a tap needs a floor of this location and "
                        + "both coordinates.");
            }

            if (tap.attachmentType() == AttachmentType.MIRROR_PORT) {
                if (tap.infrastructureId() == null || !devices.containsKey(tap.infrastructureId())
                        || tap.connectionId() != null) {
                    throw new IllegalArgumentException("A tap on a mirror port needs an infrastructure device of "
                            + "this location.");
                }
            } else if (tap.attachmentType() == AttachmentType.INLINE) {
                if (tap.connectionId() == null || !connections.containsKey(tap.connectionId())
                        || tap.infrastructureId() != null) {
                    throw new IllegalArgumentException("An inline tap needs a connection of this location.");
                }
            } else if (tap.infrastructureId() != null || tap.connectionId() != null) {
                throw new IllegalArgumentException("The attachment of a tap needs a type.");
            }
        }

        return new BuildingState(validNorth(building.north()), validatedFloors, building.infrastructure(),
                building.connections(), building.taps());
    }

    public void onTapMoved(Handle handle, UUID tapUuid, @Nullable UUID locationId, @Nullable UUID floorId) {
        handle.createUpdate("UPDATE taps SET floor_x = NULL, floor_y = NULL WHERE uuid = :uuid " +
                        "AND (location_uuid IS DISTINCT FROM :location_id OR floor_uuid IS DISTINCT FROM :floor_id)")
                .bind("uuid", tapUuid)
                .bind("location_id", locationId)
                .bind("floor_id", floorId)
                .execute();

        if (locationId == null) {
            handle.createUpdate("DELETE FROM location_tap_attachments WHERE tap_uuid = :tap_uuid")
                    .bind("tap_uuid", tapUuid)
                    .execute();
        } else {
            deleteAttachmentsElsewhere(handle, tapUuid, locationId);
        }

        recordTapPlacements(handle);
    }

    private void deleteAttachmentsElsewhere(Handle handle, UUID tapUuid, UUID locationId) {
        handle.createUpdate("DELETE FROM location_tap_attachments WHERE tap_uuid = :tap_uuid " +
                        "AND uuid NOT IN (SELECT uuid FROM (" + ATTACHMENTS_OF_LOCATION + ") AS attachments)")
                .bind("tap_uuid", tapUuid)
                .bind("location_id", locationId)
                .execute();
    }

    public static List<Shape> validateLayout(@Nullable List<Shape> shapes) {
        if (shapes == null) {
            throw new IllegalArgumentException("No shapes passed.");
        }

        if (shapes.size() > MAXIMUM_SHAPES_PER_FLOOR) {
            throw new IllegalArgumentException("A floor can have up to " + MAXIMUM_SHAPES_PER_FLOOR + " shapes.");
        }

        List<Shape> validated = Lists.newArrayList();
        for (Shape shape : shapes) {
            if (shape == null) {
                throw new IllegalArgumentException("Empty shape passed.");
            }

            ShapeKind kind = parse(ShapeKind.class, shape.kind(), "shape kind");
            boolean line = kind == ShapeKind.WALL || kind == ShapeKind.PROPERTY_LINE || kind == ShapeKind.DOOR;
            boolean closed = !line && kind != ShapeKind.LANDMARK;

            List<double[]> points = shape.points();
            int count = points == null ? 0 : points.size();
            if (kind == ShapeKind.LANDMARK) {
                if (count != 1) {
                    throw new IllegalArgumentException("A landmark needs one point.");
                }
            } else if (kind == ShapeKind.DOOR) {
                if (count != 2) {
                    throw new IllegalArgumentException("A door needs two points.");
                }
            } else if (count < (closed ? 3 : 2)) {
                throw new IllegalArgumentException(closed
                        ? "Outer walls, rooms, staircases, elevators, risers, streets and areas need at least three "
                        + "corners."
                        : "Walls and property lines need at least two points.");
            }

            if (points.size() > MAXIMUM_POINTS_PER_SHAPE) {
                throw new IllegalArgumentException("A shape can have up to " + MAXIMUM_POINTS_PER_SHAPE + " points.");
            }

            List<double[]> rounded = Lists.newArrayList();
            for (double[] point : points) {
                if (point == null || point.length != 2) {
                    throw new IllegalArgumentException("A point needs an X and a Y coordinate.");
                }

                rounded.add(new double[]{validCoordinate(point[0]), validCoordinate(point[1])});
            }

            String outdoorType = null;
            Float pathLossExponent = null;
            if (kind == ShapeKind.OUTDOOR) {
                outdoorType = parse(OutdoorType.class, shape.outdoorType(), "outdoor area type").name();
                pathLossExponent = validPathLossExponent(shape.pathLossExponent() == null
                        ? DEFAULT_OUTDOOR_PATH_LOSS_EXPONENT : shape.pathLossExponent());
            }

            validated.add(new Shape(
                    kind.name(),
                    outdoorType,
                    validName(shape.name(), false),
                    closed,
                    pathLossExponent,
                    rounded,
                    kind != ShapeKind.ROOM || shape.roomUse() == null
                            ? null : parse(RoomUse.class, shape.roomUse(), "room use").name(),
                    kind == ShapeKind.ROOM ? validColor(shape.color()) : null,
                    kind == ShapeKind.LANDMARK
                            ? parse(LandmarkType.class, shape.landmarkType(), "landmark type").name() : null
            ));
        }

        return validated;
    }

    public static <E extends Enum<E>> E parse(Class<E> type, @Nullable String value, String description) {
        if (value != null) {
            for (E constant : type.getEnumConstants()) {
                if (constant.name().equals(value)) {
                    return constant;
                }
            }
        }

        throw new IllegalArgumentException("Unknown " + description + ".");
    }

    public static double validCoordinate(@Nullable Double value) {
        if (value == null || !Double.isFinite(value) || Math.abs(value) > MAXIMUM_COORDINATE_METERS) {
            throw new IllegalArgumentException("Coordinates must be within " + (int) MAXIMUM_COORDINATE_METERS
                    + " meters of the origin of the floor plan.");
        }

        return Math.round(value * 1000.0) / 1000.0;
    }

    @Nullable
    public static String validMacAddress(@Nullable String macAddress) {
        String trimmed = macAddress == null ? "" : macAddress.trim().replace('-', ':').toUpperCase();
        if (trimmed.isEmpty()) {
            return null;
        }

        if (!Tools.isValidMacAddress(trimmed)) {
            throw new IllegalArgumentException("A MAC address has six pairs of hexadecimal digits, like "
                    + "00:1B:44:11:3A:B7.");
        }

        return trimmed;
    }

    public static List<String> validBssids(InfrastructureType type, @Nullable List<String> bssids) {
        if (bssids == null || bssids.isEmpty()) {
            return List.of();
        }

        if (type != InfrastructureType.ACCESS_POINT) {
            throw new IllegalArgumentException("Only access points have BSSIDs.");
        }

        List<String> valid = Lists.newArrayList();
        for (String bssid : bssids) {
            String address = validMacAddress(bssid);
            if (address == null) {
                throw new IllegalArgumentException("Empty BSSID passed.");
            }

            if (!valid.contains(address)) {
                valid.add(address);
            }
        }

        if (valid.size() > MAXIMUM_BSSIDS_PER_ACCESS_POINT) {
            throw new IllegalArgumentException("An access point can have up to " + MAXIMUM_BSSIDS_PER_ACCESS_POINT
                    + " BSSIDs.");
        }

        valid.sort(String::compareTo);
        return valid;
    }

    @Nullable
    public static String validName(@Nullable String name, boolean required) {
        // Control characters and overrides of the writing direction have no place in a name that is drawn and exported.
        String trimmed = name == null ? "" : name.replaceAll("[\\p{Cc}\u202A-\u202E\u2066-\u2069]", " ").trim();
        if (trimmed.isEmpty()) {
            if (required) {
                throw new IllegalArgumentException("A name is required.");
            }

            return null;
        }

        if (trimmed.length() > MAXIMUM_NAME_LENGTH) {
            throw new IllegalArgumentException("Names can have up to " + MAXIMUM_NAME_LENGTH + " characters.");
        }

        return trimmed;
    }

    @Nullable
    public static String validColor(@Nullable String color) {
        String trimmed = color == null ? "" : color.trim().toLowerCase();
        if (trimmed.isEmpty()) {
            return null;
        }

        if (!trimmed.matches("#[0-9a-f]{6}")) {
            throw new IllegalArgumentException("A color is written like #1d30d7.");
        }

        return trimmed;
    }

    @Nullable
    public static Float validNorth(@Nullable Float value) {
        if (value == null) {
            return null;
        }

        if (!Float.isFinite(value) || value < -360.0f || value > 360.0f) {
            throw new IllegalArgumentException("North must be between 0 and 360 degrees.");
        }

        return (float) (Math.round(((value % 360.0f) + 360.0f) % 360.0f * 10.0f) / 10.0f) % 360.0f;
    }

    @Nullable
    public static String validTypeLabel(InfrastructureType type, @Nullable String label) {
        String trimmed = label == null ? "" : label.trim();
        if (type != InfrastructureType.OTHER || trimmed.isEmpty()) {
            return null;
        }

        if (trimmed.length() > MAXIMUM_TYPE_LABEL_LENGTH || trimmed.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("The kind of a device can have up to " + MAXIMUM_TYPE_LABEL_LENGTH
                    + " characters.");
        }

        return trimmed;
    }

    public static float validPathLossExponent(@Nullable Float value) {
        if (value == null || !Float.isFinite(value) || value < 1.0f || value > 10.0f) {
            throw new IllegalArgumentException("The path loss exponent must be between 1.0 and 10.0.");
        }

        return Math.round(value * 10.0f) / 10.0f;
    }

    public static float validCeilingHeight(@Nullable Float value) {
        if (value == null || !Float.isFinite(value) || value < 1.5f || value > 30.0f) {
            throw new IllegalArgumentException("The floor height must be between 1.5 and 30 meters.");
        }

        return Math.round(value * 100.0f) / 100.0f;
    }

    public static long validFloorNumber(@Nullable Long value) {
        if (value == null || value < -100 || value > 1000) {
            throw new IllegalArgumentException("The floor number must be between -100 and 1000.");
        }

        return value;
    }

    @Nullable
    public static Integer validSpeed(@Nullable Integer speedMbps) {
        if (speedMbps != null && (speedMbps < 1 || speedMbps > 1_000_000)) {
            throw new IllegalArgumentException("The speed must be between 1 and 1,000,000 Mbit/s.");
        }

        return speedMbps;
    }

}
