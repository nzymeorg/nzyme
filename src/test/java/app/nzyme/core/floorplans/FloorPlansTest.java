package app.nzyme.core.floorplans;

import com.google.common.collect.Lists;
import org.testng.annotations.Test;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.testng.Assert.*;

public class FloorPlansTest {

    private static final List<double[]> TRIANGLE = List.of(new double[]{0, 0}, new double[]{4, 0}, new double[]{4, 3});

    private static FloorPlans.Shape shape(String kind, String outdoorType, Float pathLossExponent, List<double[]> points) {
        return new FloorPlans.Shape(kind, outdoorType, " Name ", false, pathLossExponent, points);
    }

    @Test
    public void testValidLayoutIsNormalized() {
        List<FloorPlans.Shape> layout = FloorPlans.validateLayout(List.of(
                shape("OUTLINE", "YARD", 4.0f, TRIANGLE),
                shape("WALL", null, null, List.of(new double[]{0.12345, 1}, new double[]{2, 1})),
                shape("OUTDOOR", "PARKING_LOT", null, TRIANGLE),
                shape("OUTDOOR", "ROOF", 2.44f, TRIANGLE),
                shape("STAIRCASE", null, null, TRIANGLE)
        ));

        assertEquals(layout.size(), 5);
        assertEquals(layout.get(4).kind(), "STAIRCASE");
        assertTrue(layout.get(4).closed());

        assertTrue(layout.get(0).closed());
        assertNull(layout.get(0).outdoorType());
        assertNull(layout.get(0).pathLossExponent());
        assertEquals(layout.get(0).name(), "Name");

        assertFalse(layout.get(1).closed());
        assertEquals(layout.get(1).points().get(0)[0], 0.123);

        assertTrue(layout.get(2).closed());
        assertEquals(layout.get(2).outdoorType(), "PARKING_LOT");
        assertEquals(layout.get(2).pathLossExponent(), FloorPlans.DEFAULT_OUTDOOR_PATH_LOSS_EXPONENT);
        assertEquals(layout.get(3).pathLossExponent(), 2.4f);
    }

    private static FloorPlans.Shape shape(String kind, List<double[]> points, String roomUse, String color,
                                          String landmarkType) {
        return new FloorPlans.Shape(kind, null, null, false, null, points, roomUse, color, landmarkType);
    }

    @Test
    public void testNewShapeKindsAreNormalized() {
        List<double[]> line = TRIANGLE.subList(0, 2), point = TRIANGLE.subList(0, 1);
        List<FloorPlans.Shape> layout = FloorPlans.validateLayout(List.of(
                shape("ROOM", TRIANGLE, "SERVER_ROOM", " #1D30D7 ", "TREE"),
                shape("ROOM", TRIANGLE, null, null, null),
                shape("ELEVATOR", TRIANGLE, "OFFICE", "#ffffff", null),
                shape("RISER", TRIANGLE, null, null, null),
                shape("DOOR", line, null, null, null),
                shape("STREET", TRIANGLE, null, null, null),
                shape("PROPERTY_LINE", line, null, null, null),
                shape("PROPERTY_LINE", TRIANGLE, null, null, null),
                shape("NEIGHBOR", TRIANGLE, null, null, null),
                shape("LANDMARK", point, null, null, "TREE")
        ));

        assertEquals(layout.get(0).roomUse(), "SERVER_ROOM");
        assertEquals(layout.get(0).color(), "#1d30d7");
        assertNull(layout.get(0).landmarkType());
        assertNull(layout.get(1).roomUse());
        assertNull(layout.get(1).color());

        assertTrue(layout.get(2).closed());
        assertNull(layout.get(2).roomUse());
        assertNull(layout.get(2).color());
        assertTrue(layout.get(3).closed());

        assertFalse(layout.get(4).closed());
        assertTrue(layout.get(5).closed());
        assertFalse(layout.get(6).closed());
        assertFalse(layout.get(7).closed());
        assertEquals(layout.get(7).points().size(), 3);
        assertTrue(layout.get(8).closed());
        assertFalse(layout.get(9).closed());
        assertEquals(layout.get(9).landmarkType(), "TREE");
    }

    @Test
    public void testInvalidNewShapeKindsAreRejected() {
        List<double[]> line = TRIANGLE.subList(0, 2), point = TRIANGLE.subList(0, 1);
        List<FloorPlans.Shape> invalid = List.of(
                shape("ROOM", TRIANGLE, "POOL", null, null),
                shape("ROOM", TRIANGLE, null, "blue", null),
                shape("ROOM", TRIANGLE, null, "#12345", null),
                shape("ELEVATOR", line, null, null, null),
                shape("RISER", line, null, null, null),
                shape("DOOR", TRIANGLE, null, null, null),
                shape("DOOR", point, null, null, null),
                shape("STREET", line, null, null, null),
                shape("PROPERTY_LINE", point, null, null, null),
                shape("NEIGHBOR", line, null, null, null),
                shape("LANDMARK", line, null, null, "TREE"),
                shape("LANDMARK", point, null, null, null),
                shape("LANDMARK", point, null, null, "FOUNTAIN")
        );

        for (FloorPlans.Shape shape : invalid) {
            assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateLayout(List.of(shape)));
        }
    }

    @Test
    public void testNorthAndTypeLabel() {
        assertNull(FloorPlans.validNorth(null));
        assertEquals(FloorPlans.validNorth(0f), 0f);
        assertEquals(FloorPlans.validNorth(90.04f), 90f);
        assertEquals(FloorPlans.validNorth(-90f), 270f);
        assertEquals(FloorPlans.validNorth(360f), 0f);
        assertEquals(FloorPlans.validNorth(359.96f), 0f);
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validNorth(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validNorth(720f));

        assertEquals(FloorPlans.validTypeLabel(FloorPlans.InfrastructureType.OTHER, " Camera "), "Camera");
        assertNull(FloorPlans.validTypeLabel(FloorPlans.InfrastructureType.OTHER, "  "));
        assertNull(FloorPlans.validTypeLabel(FloorPlans.InfrastructureType.SWITCH, "Camera"));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validTypeLabel(
                FloorPlans.InfrastructureType.OTHER, "x".repeat(FloorPlans.MAXIMUM_TYPE_LABEL_LENGTH + 1)));
    }

    @Test
    public void testBssidsOfAccessPoints() {
        FloorPlans.InfrastructureType accessPoint = FloorPlans.InfrastructureType.ACCESS_POINT;

        assertTrue(FloorPlans.validBssids(accessPoint, null).isEmpty());
        assertTrue(FloorPlans.validBssids(FloorPlans.InfrastructureType.SWITCH, List.of()).isEmpty());
        assertEquals(
                FloorPlans.validBssids(accessPoint, List.of("aa-bb-cc-00-11-21", " AA:BB:CC:00:11:20 ", "aa:bb:cc:00:11:20")),
                List.of("AA:BB:CC:00:11:20", "AA:BB:CC:00:11:21")
        );

        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validBssids(
                FloorPlans.InfrastructureType.SWITCH, List.of("AA:BB:CC:00:11:20")));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validBssids(accessPoint, List.of("AA:BB:CC:00:11")));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validBssids(accessPoint, List.of(" ")));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validBssids(accessPoint,
                Collections.singletonList(null)));

        List<String> many = Lists.newArrayList();
        for (int i = 0; i < FloorPlans.MAXIMUM_BSSIDS_PER_ACCESS_POINT; i++) {
            many.add(String.format("AA:BB:CC:00:00:%02X", i));
        }
        assertEquals(FloorPlans.validBssids(accessPoint, many).size(), FloorPlans.MAXIMUM_BSSIDS_PER_ACCESS_POINT);
        many.add("AA:BB:CC:00:01:00");
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validBssids(accessPoint, many));
    }

    @Test
    public void testBssidBelongsToOneAccessPointOfABuilding() {
        List<FloorPlans.InfrastructureState> devices = List.of(
                new FloorPlans.InfrastructureState(DEVICE_A, FLOOR_1, "ACCESS_POINT", null, "a", null, 1, 1,
                        List.of("AA:BB:CC:00:11:20", "AA:BB:CC:00:11:21")),
                new FloorPlans.InfrastructureState(DEVICE_B, FLOOR_1, "ACCESS_POINT", null, "b", null, 2, 2,
                        List.of("AA:BB:CC:00:22:20"))
        );
        FloorPlans.BuildingState valid = FloorPlans.validateBuilding(
                new FloorPlans.BuildingState(null, FLOORS, devices, List.of(), List.of()));
        assertEquals(valid.infrastructure().get(0).bssids().size(), 2);

        List<FloorPlans.InfrastructureState> shared = List.of(
                devices.get(0),
                new FloorPlans.InfrastructureState(DEVICE_B, FLOOR_1, "ACCESS_POINT", null, "b", null, 2, 2,
                        List.of("AA:BB:CC:00:11:21"))
        );
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateBuilding(
                new FloorPlans.BuildingState(null, FLOORS, shared, List.of(), List.of())));
    }

    @Test
    public void testControlCharactersAreTakenOutOfNames() {
        assertEquals(FloorPlans.validName(" Lab\u0000\u000B 1\u202E ", true), "Lab   1");
        assertNull(FloorPlans.validName("\u0001\u001B", false));
    }

    @Test
    public void testEmptyLayoutIsValid() {
        assertTrue(FloorPlans.validateLayout(List.of()).isEmpty());
    }

    @Test
    public void testInvalidLayoutsAreRejected() {
        List<List<FloorPlans.Shape>> invalid = Lists.newArrayList();
        invalid.add(null);
        invalid.add(Collections.singletonList(null));
        invalid.add(List.of(shape("POOL", null, null, TRIANGLE)));
        invalid.add(List.of(shape("outline", null, null, TRIANGLE)));
        invalid.add(List.of(shape(null, null, null, TRIANGLE)));
        invalid.add(List.of(shape("ROOM", null, null, TRIANGLE.subList(0, 2))));
        invalid.add(List.of(shape("WALL", null, null, TRIANGLE.subList(0, 1))));
        invalid.add(List.of(shape("WALL", null, null, null)));
        invalid.add(List.of(shape("OUTDOOR", null, null, TRIANGLE)));
        invalid.add(List.of(shape("OUTDOOR", "POOL", null, TRIANGLE)));
        invalid.add(List.of(shape("OUTDOOR", "YARD", 0.5f, TRIANGLE)));
        invalid.add(List.of(shape("OUTDOOR", "YARD", Float.NaN, TRIANGLE)));
        invalid.add(List.of(shape("WALL", null, null, List.of(new double[]{0, 0}, new double[]{Double.NaN, 1}))));
        invalid.add(List.of(shape("WALL", null, null, List.of(new double[]{0, 0}, new double[]{Double.POSITIVE_INFINITY, 1}))));
        invalid.add(List.of(shape("WALL", null, null, List.of(new double[]{0, 0}, new double[]{FloorPlans.MAXIMUM_COORDINATE_METERS + 1, 1}))));
        invalid.add(List.of(shape("WALL", null, null, List.of(new double[]{0, 0}, new double[]{1, 1, 1}))));
        invalid.add(List.of(shape("WALL", null, null, Lists.newArrayList(new double[]{0, 0}, null))));
        invalid.add(List.of(new FloorPlans.Shape("ROOM", null, "x".repeat(FloorPlans.MAXIMUM_NAME_LENGTH + 1), true, null, TRIANGLE)));
        invalid.add(Collections.nCopies(FloorPlans.MAXIMUM_SHAPES_PER_FLOOR + 1, shape("ROOM", null, null, TRIANGLE)));
        invalid.add(List.of(shape("WALL", null, null,
                Collections.nCopies(FloorPlans.MAXIMUM_POINTS_PER_SHAPE + 1, new double[]{1, 1}))));

        for (List<FloorPlans.Shape> layout : invalid) {
            assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateLayout(layout));
        }
    }

    @Test
    public void testLimitsAreAccepted() {
        FloorPlans.validateLayout(Collections.nCopies(FloorPlans.MAXIMUM_SHAPES_PER_FLOOR, shape("ROOM", null, null, TRIANGLE)));
        FloorPlans.validateLayout(List.of(shape("WALL", null, null,
                Collections.nCopies(FloorPlans.MAXIMUM_POINTS_PER_SHAPE, new double[]{1, 1}))));
        FloorPlans.validateLayout(List.of(shape("WALL", null, null,
                List.of(new double[]{-FloorPlans.MAXIMUM_COORDINATE_METERS, 0}, new double[]{FloorPlans.MAXIMUM_COORDINATE_METERS, 0}))));
    }

    @Test
    public void testFloorSettings() {
        assertEquals(FloorPlans.validFloorNumber(-100L), -100);
        assertEquals(FloorPlans.validFloorNumber(1000L), 1000);
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validFloorNumber(null));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validFloorNumber(1001L));

        assertEquals(FloorPlans.validCeilingHeight(3.456f), 3.46f);
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validCeilingHeight(1.0f));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validCeilingHeight(Float.POSITIVE_INFINITY));

        assertNull(FloorPlans.validName("   ", false));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validName("   ", true));

        assertNull(FloorPlans.validSpeed(null));
        assertEquals(FloorPlans.validSpeed(10000), Integer.valueOf(10000));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validSpeed(0));
    }

    private static final UUID FLOOR_1 = UUID.randomUUID(), FLOOR_2 = UUID.randomUUID();
    private static final UUID DEVICE_A = UUID.randomUUID(), DEVICE_B = UUID.randomUUID();
    private static final UUID CONNECTION = UUID.randomUUID(), TAP = UUID.randomUUID();

    private static FloorPlans.FloorState floor(UUID id, long number, UUID layoutFloorId) {
        return new FloorPlans.FloorState(id, number, null, 3.0f, 3.0f, layoutFloorId,
                List.of(shape("ROOM", null, null, TRIANGLE)));
    }

    private static FloorPlans.BuildingState building(List<FloorPlans.FloorState> floors,
                                                     List<FloorPlans.ConnectionState> connections,
                                                     List<FloorPlans.TapState> taps) {
        return new FloorPlans.BuildingState(null, floors, List.of(
                new FloorPlans.InfrastructureState(DEVICE_A, FLOOR_1, "SWITCH", null, "a", null, 1, 1),
                new FloorPlans.InfrastructureState(DEVICE_B, FLOOR_1, "ROUTER", null, "b", "00:1B:44:11:3A:B7", 2, 2)
        ), connections, taps);
    }

    private static final List<FloorPlans.FloorState> FLOORS = List.of(floor(FLOOR_1, 1, null), floor(FLOOR_2, 2, FLOOR_1));
    private static final List<FloorPlans.ConnectionState> CONNECTIONS =
            List.of(new FloorPlans.ConnectionState(CONNECTION, DEVICE_A, DEVICE_B, 1000));

    @Test
    public void testValidBuildingKeepsLayoutsOfSourceFloorsOnly() {
        FloorPlans.BuildingState building = FloorPlans.validateBuilding(building(FLOORS, CONNECTIONS, List.of(
                new FloorPlans.TapState(TAP, FLOOR_2, 1.0, 2.0, FloorPlans.AttachmentType.INLINE, null, CONNECTION)
        )));

        assertEquals(building.floors().get(0).shapes().size(), 1);
        assertTrue(building.floors().get(0).shapes().get(0).closed());
        assertTrue(building.floors().get(1).shapes().isEmpty());
    }

    @Test
    public void testShapesOfAllFloorsTogetherAreLimited() {
        List<FloorPlans.Shape> layout = Lists.newArrayList();
        for (int i = 0; i < FloorPlans.MAXIMUM_SHAPES_PER_FLOOR; i++) {
            layout.add(new FloorPlans.Shape("ROOM", null, null, true, null, TRIANGLE));
        }

        List<FloorPlans.FloorState> floors = Lists.newArrayList();
        for (int i = 0; i <= FloorPlans.MAXIMUM_SHAPES_PER_LOCATION / FloorPlans.MAXIMUM_SHAPES_PER_FLOOR; i++) {
            floors.add(new FloorPlans.FloorState(UUID.randomUUID(), i, null, 3.0f, 3.0f, null, layout));
        }

        try {
            FloorPlans.validateBuilding(new FloorPlans.BuildingState(null, floors, List.of(), List.of(), List.of()));
            fail("A building with too many shapes was accepted.");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains(String.valueOf(FloorPlans.MAXIMUM_SHAPES_PER_LOCATION)), e.getMessage());
        }

        floors.remove(floors.size() - 1);
        assertEquals(FloorPlans.validateBuilding(new FloorPlans.BuildingState(null, floors, List.of(), List.of(), List.of())).floors().size(), floors.size());

        List<double[]> manyCorners = Lists.newArrayList();
        for (int i = 0; i < FloorPlans.MAXIMUM_POINTS_PER_SHAPE; i++) {
            manyCorners.add(new double[]{Math.cos(i * 0.03) * 50, Math.sin(i * 0.03) * 50});
        }

        List<FloorPlans.Shape> heavy = Lists.newArrayList();
        for (int i = 0; i < FloorPlans.MAXIMUM_SHAPES_PER_FLOOR; i++) {
            heavy.add(new FloorPlans.Shape("ROOM", null, null, true, null, manyCorners));
        }

        UUID source = UUID.randomUUID();
        List<FloorPlans.FloorState> repeated = Lists.newArrayList(new FloorPlans.FloorState(source, 0, null, 3.0f, 3.0f, null, heavy));
        for (int i = 1; i < 50; i++) {
            repeated.add(new FloorPlans.FloorState(UUID.randomUUID(), i, null, 3.0f, 3.0f, source, List.of()));
        }
        assertEquals(FloorPlans.validateBuilding(new FloorPlans.BuildingState(null, repeated, List.of(), List.of(), List.of())).floors().size(), 50);

        repeated.add(new FloorPlans.FloorState(UUID.randomUUID(), 50, null, 3.0f, 3.0f, null, heavy.subList(0, 1)));
        try {
            FloorPlans.validateBuilding(new FloorPlans.BuildingState(null, repeated, List.of(), List.of(), List.of()));
            fail("A building with too many corners was accepted.");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains(String.valueOf(FloorPlans.MAXIMUM_POINTS_PER_LOCATION)), e.getMessage());
        }
    }

    @Test
    public void testBuildingWithBrokenFloorsIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateBuilding(
                building(List.of(floor(FLOOR_1, 1, null), floor(FLOOR_2, 1, null)), CONNECTIONS, List.of())));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateBuilding(
                building(List.of(floor(FLOOR_1, 1, null), floor(FLOOR_1, 2, null)), CONNECTIONS, List.of())));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateBuilding(
                building(List.of(floor(FLOOR_1, 1, FLOOR_1)), CONNECTIONS, List.of())));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateBuilding(
                building(List.of(floor(FLOOR_1, 1, UUID.randomUUID())), CONNECTIONS, List.of())));

        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateBuilding(
                building(List.of(floor(FLOOR_2, 2, null)), CONNECTIONS, List.of())));
    }

    @Test
    public void testBuildingWithBrokenConnectionsIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateBuilding(building(FLOORS,
                List.of(new FloorPlans.ConnectionState(CONNECTION, DEVICE_A, DEVICE_A, null)), List.of())));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateBuilding(building(FLOORS,
                List.of(new FloorPlans.ConnectionState(CONNECTION, DEVICE_A, UUID.randomUUID(), null)), List.of())));
        assertThrows(IllegalArgumentException.class, () -> FloorPlans.validateBuilding(building(FLOORS, List.of(
                new FloorPlans.ConnectionState(CONNECTION, DEVICE_A, DEVICE_B, null),
                new FloorPlans.ConnectionState(UUID.randomUUID(), DEVICE_B, DEVICE_A, null)
        ), List.of())));
    }

    @Test
    public void testBuildingWithBrokenTapPlacementsIsRejected() {
        List<FloorPlans.TapState> broken = List.of(
                new FloorPlans.TapState(TAP, UUID.randomUUID(), 1.0, 1.0, null, null, null),
                new FloorPlans.TapState(TAP, FLOOR_1, 1.0, null, null, null, null),
                new FloorPlans.TapState(TAP, null, 1.0, 1.0, null, null, null),
                new FloorPlans.TapState(TAP, null, null, null, FloorPlans.AttachmentType.MIRROR_PORT, null, CONNECTION),
                new FloorPlans.TapState(TAP, null, null, null, FloorPlans.AttachmentType.INLINE, DEVICE_A, null),
                new FloorPlans.TapState(TAP, null, null, null, FloorPlans.AttachmentType.INLINE, null, UUID.randomUUID()),
                new FloorPlans.TapState(TAP, null, null, null, null, DEVICE_A, null)
        );

        for (FloorPlans.TapState tap : broken) {
            assertThrows(IllegalArgumentException.class,
                    () -> FloorPlans.validateBuilding(building(FLOORS, CONNECTIONS, List.of(tap))));
        }

        FloorPlans.TapState placed = new FloorPlans.TapState(TAP, FLOOR_1, 1.0, 1.0, null, null, null);
        assertThrows(IllegalArgumentException.class,
                () -> FloorPlans.validateBuilding(building(FLOORS, CONNECTIONS, List.of(placed, placed))));
    }

}
