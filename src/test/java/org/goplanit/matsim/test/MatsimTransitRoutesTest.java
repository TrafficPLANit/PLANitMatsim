package org.goplanit.matsim.test;

import static org.goplanit.matsim.test.NetworkLayerTestUtils.createCartesianNetworkWithOneLayer;
import static org.goplanit.matsim.test.NetworkLayerTestUtils.registerLinkSegmentTypeAllowing;
import static org.goplanit.matsim.test.NetworkLayerTestUtils.registerLinkWithOneSegment;
import static org.goplanit.matsim.test.NetworkLayerTestUtils.registerLinkWithTwoSegments;
import static org.goplanit.matsim.test.NetworkLayerTestUtils.registerNodeAt;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

import org.goplanit.logging.Logging;
import org.goplanit.matsim.converter.MatsimIntermodalWriter;
import org.goplanit.matsim.converter.MatsimIntermodalWriterFactory;
import org.goplanit.matsim.util.MatsimAssertionUtils;
import org.goplanit.network.MacroscopicNetwork;
import org.goplanit.network.ServiceNetwork;
import org.goplanit.service.routed.RoutedServices;
import org.goplanit.utils.id.IdGenerator;
import org.goplanit.utils.id.IdGroupingToken;
import org.goplanit.utils.mode.Mode;
import org.goplanit.utils.mode.PredefinedModeType;
import org.goplanit.utils.network.layer.MacroscopicNetworkLayer;
import org.goplanit.utils.network.layer.ServiceNetworkLayer;
import org.goplanit.utils.network.layer.macroscopic.MacroscopicLinkSegment;
import org.goplanit.utils.network.layer.macroscopic.MacroscopicLinkSegmentType;
import org.goplanit.utils.network.layer.physical.Node;
import org.goplanit.utils.network.layer.service.ServiceLegSegment;
import org.goplanit.utils.network.layer.service.ServiceNode;
import org.goplanit.utils.service.routed.RoutedService;
import org.goplanit.utils.service.routed.RoutedServicesLayer;
import org.goplanit.utils.time.ExtendedLocalTime;
import org.goplanit.utils.zoning.TransferZoneType;
import org.goplanit.utils.zoning.connectoid.ZoneConnectoidType;
import org.goplanit.zoning.Zoning;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests how the MATSim writer lays out the transit routes of bus and train services on small hand-made networks: a
 * route starts on its first stop's link, a first stop on the opposite direction is used when there is no other, a
 * train starts where the trips of its line ending there arrive, else goes on from its first stop unless no trip runs
 * on the track behind it, a ferry does not look at its line, a route that cannot be written is left out while the
 * line's other routes are written, and a stop at the start of its access link segment is served from the link
 * segments going into its node that permit each mode, or from that access link segment when nothing goes into it
 *
 * @author markr
 */
public class MatsimTransitRoutesTest {

  /** the logger, giving the log output PLANit's format */
  private static Logger LOGGER = null;

  /**
   * A trip of a service departing at 08:00 over the given leg segments, each taking the given minutes
   *
   * @param service the trip belongs to
   * @param minutesPerLeg each leg segment takes
   * @param legSegments in order
   */
  private static void trip(RoutedService service, int minutesPerLeg, ServiceLegSegment... legSegments) {
    var trip = service.getTripInfo().getScheduleBasedTrips().getFactory().registerNew();
    trip.setXmlId(String.valueOf(trip.getId()));
    var departure = trip.getDepartures().getFactory().registerNew(ExtendedLocalTime.of("08:00:00"));
    departure.setXmlId(String.valueOf(departure.getId()));
    for (var legSegment : legSegments) {
      trip.addRelativeLegSegmentTiming(legSegment, LocalTime.of(0, minutesPerLeg), LocalTime.of(0, 0));
    }
  }

  /** the network written */
  private MacroscopicNetwork network;

  /** its layer */
  private MacroscopicNetworkLayer layer;

  /** the bus mode */
  private Mode bus;

  /** the train mode */
  private Mode train;

  /** the ferry mode */
  private Mode ferry;

  /** a way buses, trains and ferries may all use, so a case can run any of them on the same drawn network */
  private MacroscopicLinkSegmentType way;

  /** the zoning holding the stops */
  private Zoning zoning;

  /** the service network */
  private ServiceNetwork serviceNetwork;

  /** its layer */
  private ServiceNetworkLayer serviceLayer;

  /** the routed services */
  private RoutedServices routedServices;

  /** their layer, on the service layer */
  private RoutedServicesLayer routedServicesLayer;

  /**
   * A stop of buses, trains and ferries: a transfer zone at the downstream node of its first access link segment, with
   * a connectoid there for each access link segment, vehicles stopping at the end of it
   *
   * @param accessLinkSegments the vehicles stop at the end of
   */
  private void stop(MacroscopicLinkSegment... accessLinkSegments) {
    stop(true, accessLinkSegments);
  }

  /**
   * A stop of buses, trains and ferries: a transfer zone at the node of its first access link segment, its end or its
   * start, with a connectoid there for each access link segment
   *
   * @param atEnd true for a stop at the end of its access link segments, false for one at their start, as a stop at
   *              the start of a route with only a way out
   * @param accessLinkSegments of the stop
   */
  private void stop(boolean atEnd, MacroscopicLinkSegment... accessLinkSegments) {
    var transferZone = zoning.getTransferZones().getFactory().registerNew(TransferZoneType.POLE, true);
    transferZone.setGeometry((atEnd ? accessLinkSegments[0].getDownstreamVertex() :
        accessLinkSegments[0].getUpstreamVertex()).getPosition());
    for (var accessLinkSegment : accessLinkSegments) {
      var connectoid = zoning.getTransferConnectoids().getFactory().registerNewWithDirectedEntry(
          transferZone, atEnd, accessLinkSegment, ZoneConnectoidType.PT_VEHICLE_STOP);
      connectoid.setXmlId(String.valueOf(connectoid.getId()));
      var accessZoneEntry = connectoid.getAccessZoneEntry(transferZone, ZoneConnectoidType.PT_VEHICLE_STOP);
      accessZoneEntry.addExplicitAllowedMode(bus);
      accessZoneEntry.addExplicitAllowedMode(train);
      accessZoneEntry.addExplicitAllowedMode(ferry);
    }
  }

  /**
   * A routed service of a mode, without trips
   *
   * @param mode of the service
   * @return the service
   */
  private RoutedService service(Mode mode) {
    var service = routedServicesLayer.getServicesByMode(mode).getFactory().registerNew();
    service.setXmlId(String.valueOf(service.getId()));
    return service;
  }

  /**
   * A service node of the service layer
   *
   * @return the service node
   */
  private ServiceNode serviceNode() {
    var serviceNode = serviceLayer.getServiceNodes().getFactory().registerNew();
    serviceNode.setXmlId(String.valueOf(serviceNode.getId()));
    return serviceNode;
  }

  /**
   * A leg segment between two service nodes over the given link segments
   *
   * @param from service node it leaves
   * @param to service node it arrives at
   * @param linkSegments it runs over
   * @return the leg segment
   */
  private ServiceLegSegment legSegment(ServiceNode from, ServiceNode to, MacroscopicLinkSegment... linkSegments) {
    var leg = serviceLayer.getLegs().getFactory().registerNew(from, to, true);
    leg.setXmlId(String.valueOf(leg.getId()));
    var legSegment = serviceLayer.getLegSegments().getFactory().registerNew(leg, true, true);
    legSegment.setXmlId(String.valueOf(legSegment.getId()));
    legSegment.setPhysicalParentSegments(List.of(linkSegments));
    return legSegment;
  }

  /**
   * Write the network, zoning and services to MATSim
   *
   * @return the writer
   * @throws Exception when writing fails
   */
  private MatsimIntermodalWriter write() throws Exception {
    var writer = MatsimIntermodalWriterFactory.create(outputDir.toAbsolutePath().toString());
    writer.getSettings().setWriteAsGZip(false);
    writer.writeWithServices(network, zoning, serviceNetwork, routedServices);
    return writer;
  }

  /** where the files are written, not private as JUnit fills it in */
  @TempDir
  protected Path outputDir;

  /**
   * Create the logger once for all tests of the class
   *
   * @throws Exception when the log file cannot be opened
   */
  @BeforeAll
  public static void setUpLogger() throws Exception {
    if (LOGGER == null) {
      LOGGER = Logging.createLogger(MatsimTransitRoutesTest.class);
    }
  }

  /** Close the logger after all tests of the class */
  @AfterAll
  public static void tearDownLogger() {
    Logging.closeLogger(LOGGER);
  }

  /**
   * A network in meters with buses, trains and ferries, an empty zoning, and routed services without services on a
   * service layer
   */
  @BeforeEach
  public void setUp() {
    IdGenerator.reset();
    network = createCartesianNetworkWithOneLayer(
        PredefinedModeType.BUS, PredefinedModeType.TRAIN, PredefinedModeType.FERRY);
    bus = network.getModes().get(PredefinedModeType.BUS);
    train = network.getModes().get(PredefinedModeType.TRAIN);
    ferry = network.getModes().get(PredefinedModeType.FERRY);
    layer = network.getTransportLayers().getFirst();
    way = registerLinkSegmentTypeAllowing(layer, "way", 1000, 50, bus, train, ferry);

    var token = IdGroupingToken.collectGlobalToken();
    zoning = new Zoning(token, layer.getLayerIdGroupingToken());
    serviceNetwork = new ServiceNetwork(token, network);
    serviceLayer = serviceNetwork.getTransportLayers().getFactory().registerNew(layer);
    routedServices = new RoutedServices(token, serviceNetwork);
    routedServicesLayer = routedServices.getLayers().getFactory().registerNew(serviceLayer);
  }

  /** Reset the ids after each test */
  @AfterEach
  public void tearDown() {
    IdGenerator.reset();
  }

  /**
   * "A bus that turns at its first stop": stop A's only facility is on 1-&gt;0, the opposite of the 0-&gt;1 the trip
   * leaves by, so the route starts on 1-&gt;0 and turns back onto 0-&gt;1
   * <pre>
   *   0 ======= 1      two-way
   *   stop A at 0 reached along 1-&gt;0, stop B at 1 reached along 0-&gt;1
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void busTurningAtItsFirstStopIsWritten() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    var link = registerLinkWithTwoSegments(layer, node0, node1, way);
    var segment01 = link.getLinkSegmentAb();
    var segment10 = link.getLinkSegmentBa();
    stop(segment10);
    stop(segment01);
    trip(service(bus), 1, legSegment(serviceNode(), serviceNode(), segment01));

    var writer = write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(List.of(segment10.getXmlId(), segment01.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
    assertEquals(0, writer.getRoutedServicesWriterStats().getPtWriterStats().getTransitRoutesSkipped());
  }

  /**
   * "A facility that needs no turn is preferred": stop A has facilities on 2-&gt;0, from which the trip leads on along
   * 0-&gt;1, and on 1-&gt;0, its opposite, so the route starts on 2-&gt;0
   * <pre>
   *   2 ------&gt; 0 ======= 1      2-&gt;0 one-way, 0-1 two-way
   *   stop A at 0 reached along 2-&gt;0 and 1-&gt;0, stop B at 1 reached along 0-&gt;1
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void firstStopFacilityNeedingNoTurnIsPreferred() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    Node node2 = registerNodeAt(layer, -100, 0);
    var link = registerLinkWithTwoSegments(layer, node0, node1, way);
    var segment01 = link.getLinkSegmentAb();
    var segment20 = registerLinkWithOneSegment(layer, node2, node0, way);
    stop(segment20, link.getLinkSegmentBa());
    stop(segment01);
    trip(service(bus), 1, legSegment(serviceNode(), serviceNode(), segment01));

    write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(List.of(segment20.getXmlId(), segment01.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
  }

  /**
   * "A train goes on towards either exit", as at a wharf left in both directions: stop A has facilities on 2-&gt;0
   * and 1-&gt;0, on through track that trains run along on both sides; the route from A to B leaving along 0-&gt;1
   * starts on 2-&gt;0 and the route from A to C leaving along 0-&gt;2 starts on 1-&gt;0, each going on
   * <pre>
   *   3 ======= 2 ======= 0 ======= 1 ======= 4      two-way
   *   stop C at 2 reached along 0-&gt;2, stop A at 0 reached along 2-&gt;0 and 1-&gt;0,
   *   stop B at 1 reached along 0-&gt;1
   *   trips A to B along 0-&gt;1, A to C along 0-&gt;2, B to A along 1-&gt;0, and C to A along 2-&gt;0
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void trainGoesOnTowardsEitherExit() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    Node node2 = registerNodeAt(layer, -100, 0);
    Node node3 = registerNodeAt(layer, -200, 0);
    Node node4 = registerNodeAt(layer, 200, 0);
    var link01 = registerLinkWithTwoSegments(layer, node0, node1, way);
    var link20 = registerLinkWithTwoSegments(layer, node2, node0, way);
    registerLinkWithTwoSegments(layer, node3, node2, way);
    registerLinkWithTwoSegments(layer, node1, node4, way);
    var segment01 = link01.getLinkSegmentAb();
    var segment10 = link01.getLinkSegmentBa();
    var segment20 = link20.getLinkSegmentAb();
    var segment02 = link20.getLinkSegmentBa();
    stop(segment02);
    stop(segment20, segment10);
    stop(segment01);
    var serviceNodeA = serviceNode();
    var serviceNodeB = serviceNode();
    var serviceNodeC = serviceNode();
    var trainService = service(train);
    trip(trainService, 1, legSegment(serviceNodeA, serviceNodeB, segment01));
    trip(trainService, 1, legSegment(serviceNodeA, serviceNodeC, segment02));
    trip(trainService, 1, legSegment(serviceNodeB, serviceNodeA, segment10));
    trip(trainService, 1, legSegment(serviceNodeC, serviceNodeA, segment20));

    write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(
            List.of(segment20.getXmlId(), segment01.getXmlId()),
            List.of(segment10.getXmlId(), segment02.getXmlId()),
            List.of(segment01.getXmlId(), segment10.getXmlId()),
            List.of(segment02.getXmlId(), segment20.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
  }

  /**
   * "A train reverses where the trips of its line ending at its first stop arrive the other way": stop A is on through
   * track, with line Y's trip from C running along 2-&gt;0, but the trip of line X ending at A arrives along 1-&gt;0,
   * the other direction of X's route from A to B, so that route starts on 1-&gt;0 and turns back onto 0-&gt;1, its
   * train most likely being the one that came in from B
   * <pre>
   *   2 ======= 0 ======= 1      two-way
   *   stop C at 2 reached along 0-&gt;2, stop A at 0 reached along 2-&gt;0 and 1-&gt;0,
   *   stop B at 1 reached along 0-&gt;1
   *   line X: trips A to B along 0-&gt;1 and B to A along 1-&gt;0; line Y: trip C to A along 2-&gt;0
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void trainReversesWhereTheTripsOfItsLineEndingAtItsFirstStopArriveTheOtherWay() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    Node node2 = registerNodeAt(layer, -100, 0);
    var link01 = registerLinkWithTwoSegments(layer, node0, node1, way);
    var link20 = registerLinkWithTwoSegments(layer, node2, node0, way);
    var segment01 = link01.getLinkSegmentAb();
    var segment10 = link01.getLinkSegmentBa();
    var segment20 = link20.getLinkSegmentAb();
    var segment02 = link20.getLinkSegmentBa();
    stop(segment02);
    stop(segment20, segment10);
    stop(segment01);
    var serviceNodeA = serviceNode();
    var serviceNodeB = serviceNode();
    var lineX = service(train);
    trip(lineX, 1, legSegment(serviceNodeA, serviceNodeB, segment01));
    trip(lineX, 1, legSegment(serviceNodeB, serviceNodeA, segment10));
    trip(service(train), 1, legSegment(serviceNode(), serviceNodeA, segment20));

    write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(
            List.of(segment10.getXmlId(), segment01.getXmlId()),
            List.of(segment01.getXmlId(), segment10.getXmlId()),
            List.of(segment02.getXmlId(), segment20.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
  }

  /**
   * "A ferry goes on although its line ends at the wharf from the other side", as at Sydney Olympic Park: wharf A has
   * facilities on 2-&gt;0, along which the line's trip from C to B passes, and on 1-&gt;0, along which the line's trip
   * from B ends at A; a ferry's line ending at a wharf is not looked at, so the route from A to B goes on from
   * 2-&gt;0
   * <pre>
   *   2 ======= 0 ======= 1      two-way water
   *   wharf C at 2 reached along 0-&gt;2, wharf A at 0 reached along 2-&gt;0 and 1-&gt;0,
   *   wharf B at 1 reached along 0-&gt;1
   *   one line: trips A to B along 0-&gt;1, B to A along 1-&gt;0, and C to B along 2-&gt;0 and 0-&gt;1
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void ferryGoesOnAlthoughItsLineEndsAtTheWharfFromTheOtherSide() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    Node node2 = registerNodeAt(layer, -100, 0);
    var link01 = registerLinkWithTwoSegments(layer, node0, node1, way);
    var link20 = registerLinkWithTwoSegments(layer, node2, node0, way);
    var segment01 = link01.getLinkSegmentAb();
    var segment10 = link01.getLinkSegmentBa();
    var segment20 = link20.getLinkSegmentAb();
    var segment02 = link20.getLinkSegmentBa();
    stop(segment02);
    stop(segment20, segment10);
    stop(segment01);
    var serviceNodeA = serviceNode();
    var serviceNodeB = serviceNode();
    var line = service(ferry);
    trip(line, 1, legSegment(serviceNodeA, serviceNodeB, segment01));
    trip(line, 1, legSegment(serviceNodeB, serviceNodeA, segment10));
    trip(line, 1, legSegment(serviceNode(), serviceNodeB, segment20, segment01));

    write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(
            List.of(segment20.getXmlId(), segment01.getXmlId()),
            List.of(segment01.getXmlId(), segment10.getXmlId()),
            List.of(segment02.getXmlId(), segment20.getXmlId(), segment01.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
  }

  /**
   * "A train reverses where only sidings lie beyond the platform", as at Bondi Junction: stop A has facilities on
   * 1-&gt;0, from the line, and on 2-&gt;0, from the sidings beyond the platform, which a crossover joins to the
   * other track; the sidings are not a dead end, but no trip runs along them, so no train arrives from there and the
   * route from A to B starts on 1-&gt;0 and turns back onto 0-&gt;1
   * <pre>
   *   1 ========= 0 ========= 2      two-way: the line into the platform at 0, the sidings beyond it at 2
   *   |                       |
   *   4 ========= 3 ==========+      two-way: the other track from 1 to 3, the crossover from 3 to the sidings at 2
   *   stop A at 0 reached along 1-&gt;0 and 2-&gt;0, stop B at 1 reached along 0-&gt;1
   *   trip A to B along 0-&gt;1
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void trainReversesWhereOnlySidingsLieBeyondThePlatform() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, -100, 0);
    Node node2 = registerNodeAt(layer, 100, 0);
    Node node3 = registerNodeAt(layer, 100, -50);
    Node node4 = registerNodeAt(layer, -100, -50);
    var link10 = registerLinkWithTwoSegments(layer, node1, node0, way);
    var link02 = registerLinkWithTwoSegments(layer, node0, node2, way);
    registerLinkWithTwoSegments(layer, node3, node2, way);
    registerLinkWithTwoSegments(layer, node4, node3, way);
    registerLinkWithTwoSegments(layer, node1, node4, way);
    var segment10 = link10.getLinkSegmentAb();
    var segment01 = link10.getLinkSegmentBa();
    stop(segment10, link02.getLinkSegmentBa());
    stop(segment01);
    trip(service(train), 1, legSegment(serviceNode(), serviceNode(), segment01));

    write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(List.of(segment10.getXmlId(), segment01.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
  }

  /**
   * "A train reverses where the track beyond the platform is a dead end": stop A has facilities on 2-&gt;0, from
   * which the route from A to B leads on along 0-&gt;1 but which comes from the dead end at 2, and on 1-&gt;0, its
   * opposite, so the route starts on 1-&gt;0 and turns back onto 0-&gt;1
   * <pre>
   *   2 ======= 0 ======= 1      two-way, 2 a dead end beyond the platform
   *   stop A at 0 reached along 2-&gt;0 and 1-&gt;0, stop B at 1 reached along 0-&gt;1
   *   trip A to B along 0-&gt;1
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void trainReversesWhereTheTrackBeyondThePlatformIsADeadEnd() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    Node node2 = registerNodeAt(layer, -100, 0);
    var link01 = registerLinkWithTwoSegments(layer, node0, node1, way);
    var link20 = registerLinkWithTwoSegments(layer, node2, node0, way);
    var segment01 = link01.getLinkSegmentAb();
    var segment10 = link01.getLinkSegmentBa();
    stop(link20.getLinkSegmentAb(), segment10);
    stop(segment01);
    trip(service(train), 1, legSegment(serviceNode(), serviceNode(), segment01));

    write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(List.of(segment10.getXmlId(), segment01.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
  }

  /**
   * "One route of three fails": three trips with other timings make three routes; the second also calls at node 2,
   * where no stop is, so it is left out whole, and the first and third are written, in the order of their trips
   * <pre>
   *   3 --&gt; 0 --&gt; 1 --&gt; 2      one-way
   *   stop A at 0 reached along 3-&gt;0, stop B at 1 reached along 0-&gt;1, no stop at 2
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void routeThatCannotBeWrittenIsLeftOut() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    Node node2 = registerNodeAt(layer, 200, 0);
    Node node3 = registerNodeAt(layer, -100, 0);
    var segment30 = registerLinkWithOneSegment(layer, node3, node0, way);
    var segment01 = registerLinkWithOneSegment(layer, node0, node1, way);
    var segment12 = registerLinkWithOneSegment(layer, node1, node2, way);
    stop(segment30);
    stop(segment01);
    var serviceNodeA = serviceNode();
    var serviceNodeB = serviceNode();
    var legAtoB = legSegment(serviceNodeA, serviceNodeB, segment01);
    var legBtoC = legSegment(serviceNodeB, serviceNode(), segment12);
    var busService = service(bus);
    trip(busService, 1, legAtoB);
    trip(busService, 1, legAtoB, legBtoC);
    trip(busService, 2, legAtoB);

    var writer = write();

    var ptStats = writer.getRoutedServicesWriterStats().getPtWriterStats();
    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(2, ptStats.getTransitRoutesWritten());
    assertEquals(1, ptStats.getTransitRoutesSkipped());
    var throughStopsAandB = List.of(segment30.getXmlId(), segment01.getXmlId());
    assertEquals(List.of(throughStopsAandB, throughStopsAandB),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
  }

  /**
   * "A later stop at the start of its link segment": stop B's node is at the start of 1-&gt;2, so its facility goes on
   * 0-&gt;1, the link segment going into its node, where MATSim serves it at node 1 and the leg from A arrives
   * <pre>
   *   3 --&gt; 0 --&gt; 1 --&gt; 2      one-way
   *   stop A at 0 reached along 3-&gt;0, stop B at the start of 1-&gt;2, stop C at 2 reached along 1-&gt;2
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void laterStopAtTheStartOfItsLinkSegmentIsServedAtItsNode() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    Node node2 = registerNodeAt(layer, 200, 0);
    Node node3 = registerNodeAt(layer, -100, 0);
    var segment30 = registerLinkWithOneSegment(layer, node3, node0, way);
    var segment01 = registerLinkWithOneSegment(layer, node0, node1, way);
    var segment12 = registerLinkWithOneSegment(layer, node1, node2, way);
    stop(segment30);
    stop(false, segment12);
    stop(segment12);
    var serviceNodeB = serviceNode();
    trip(service(bus), 1, legSegment(serviceNode(), serviceNodeB, segment01),
        legSegment(serviceNodeB, serviceNode(), segment12));

    var writer = write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(List.of(segment30.getXmlId(), segment01.getXmlId(), segment12.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
    assertEquals(0, writer.getRoutedServicesWriterStats().getPtWriterStats().getTransitRoutesSkipped());
  }

  /**
   * "A first stop at the start of its link segment": stop A's node is at the start of 0-&gt;1, so its facility goes on
   * 3-&gt;0, the link segment going into its node, and the route starts there, MATSim serving it at node 0
   * <pre>
   *   3 --&gt; 0 --&gt; 1      one-way
   *   stop A at the start of 0-&gt;1, stop B at 1 reached along 0-&gt;1
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void firstStopAtTheStartOfItsLinkSegmentStartsOnTheWayIntoItsNode() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    Node node3 = registerNodeAt(layer, -100, 0);
    var segment30 = registerLinkWithOneSegment(layer, node3, node0, way);
    var segment01 = registerLinkWithOneSegment(layer, node0, node1, way);
    stop(false, segment01);
    stop(segment01);
    trip(service(bus), 1, legSegment(serviceNode(), serviceNode(), segment01));

    var writer = write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(List.of(segment30.getXmlId(), segment01.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
    assertEquals(0, writer.getRoutedServicesWriterStats().getPtWriterStats().getTransitRoutesSkipped());
  }

  /**
   * "Each mode its own way in": stop B's node is at the start of 1-&gt;2, buses reach node 1 only along 0-&gt;1 and
   * trains only along 3-&gt;1, so B's bus facility goes on 0-&gt;1 and its train facility on 3-&gt;1, and each route
   * arrives at B along its own
   * <pre>
   *   4 --&gt; 0 --&gt; 1 --&gt; 2      one-way; 4-&gt;0 and 0-&gt;1 buses only, 1-&gt;2 every mode
   *               ^
   *               |               5-&gt;3 and 3-&gt;1 trains only
   *         5 --&gt; 3
   *   stop A at 0 reached along 4-&gt;0, stop D at 3 reached along 5-&gt;3, stop B at the start of 1-&gt;2, stop C at 2
   *   reached along 1-&gt;2; buses run A, B, C and trains D, B, C
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void stopAtTheStartOfItsLinkSegmentIsServedFromTheWayInOfEachMode() throws Exception {
    var busesOnly = registerLinkSegmentTypeAllowing(layer, "busesOnly", 1000, 50, bus);
    var trainsOnly = registerLinkSegmentTypeAllowing(layer, "trainsOnly", 1000, 50, train);
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    Node node2 = registerNodeAt(layer, 200, 0);
    Node node3 = registerNodeAt(layer, 100, -100);
    Node node4 = registerNodeAt(layer, -100, 0);
    Node node5 = registerNodeAt(layer, 100, -200);
    var segment40 = registerLinkWithOneSegment(layer, node4, node0, busesOnly);
    var segment01 = registerLinkWithOneSegment(layer, node0, node1, busesOnly);
    var segment12 = registerLinkWithOneSegment(layer, node1, node2, way);
    var segment53 = registerLinkWithOneSegment(layer, node5, node3, trainsOnly);
    var segment31 = registerLinkWithOneSegment(layer, node3, node1, trainsOnly);
    stop(segment40);
    stop(segment53);
    stop(false, segment12);
    stop(segment12);
    var busStopB = serviceNode();
    trip(service(bus), 1, legSegment(serviceNode(), busStopB, segment01),
        legSegment(busStopB, serviceNode(), segment12));
    var trainStopB = serviceNode();
    trip(service(train), 1, legSegment(serviceNode(), trainStopB, segment31),
        legSegment(trainStopB, serviceNode(), segment12));

    var writer = write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    var busRoute = List.of(segment40.getXmlId(), segment01.getXmlId(), segment12.getXmlId());
    var trainRoute = List.of(segment53.getXmlId(), segment31.getXmlId(), segment12.getXmlId());
    assertEquals(Set.of(busRoute, trainRoute),
        new HashSet<>(MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString())));
    assertEquals(0, writer.getRoutedServicesWriterStats().getPtWriterStats().getTransitRoutesSkipped());
  }

  /**
   * "A first stop with no way in": stop A's node is at the start of 0-&gt;1 and nothing goes into it, so its facility
   * stays on 0-&gt;1 and the route starts there, MATSim serving it at the end of 0-&gt;1
   * <pre>
   *   0 --&gt; 1      one-way
   *   stop A at the start of 0-&gt;1, stop B at 1 reached along 0-&gt;1
   * </pre>
   *
   * @throws Exception when writing fails
   */
  @Test
  public void firstStopWithNoWayInStartsOnTheLinkSegmentLeavingIt() throws Exception {
    Node node0 = registerNodeAt(layer, 0, 0);
    Node node1 = registerNodeAt(layer, 100, 0);
    var segment01 = registerLinkWithOneSegment(layer, node0, node1, way);
    stop(false, segment01);
    stop(segment01);
    trip(service(bus), 1, legSegment(serviceNode(), serviceNode(), segment01));

    var writer = write();

    MatsimAssertionUtils.assertStopsAlongTransitRoutes(outputDir.toString());
    assertEquals(List.of(List.of(segment01.getXmlId())),
        MatsimAssertionUtils.collectTransitRouteLinks(outputDir.toString()));
    assertEquals(0, writer.getRoutedServicesWriterStats().getPtWriterStats().getTransitRoutesSkipped());
  }
}
