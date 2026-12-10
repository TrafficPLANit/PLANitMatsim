package org.goplanit.matsim.converter;

import java.io.Writer;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalTime;
import java.util.*;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

import org.goplanit.converter.idmapping.PlanitComponentIdMappers;
import org.goplanit.matsim.converter.network.MatsimNetworkWriterSettings;
import org.goplanit.matsim.util.MatsimStopFacilityIdHelper;
import org.goplanit.matsim.xml.MatsimAttributes;
import org.goplanit.matsim.xml.MatsimTransitAttributes;
import org.goplanit.matsim.xml.MatsimTransitElements;
import org.goplanit.network.layer.macroscopic.MacroscopicNetworkLayerImpl;
import org.goplanit.service.routed.RoutedServices;
import org.goplanit.utils.exceptions.PlanItRunTimeException;
import org.goplanit.utils.graph.directed.EdgeSegment;
import org.goplanit.utils.graph.directed.EdgeSegmentUtils;
import org.goplanit.utils.misc.Pair;
import org.goplanit.utils.misc.StringUtils;
import org.goplanit.utils.mode.Mode;
import org.goplanit.utils.network.layer.macroscopic.MacroscopicLinkSegment;
import org.goplanit.utils.network.layer.physical.LinkSegment;
import org.goplanit.utils.service.routed.*;
import org.goplanit.utils.time.ExtendedLocalTime;
import org.goplanit.utils.xml.PlanitXmlWriterUtils;
import org.goplanit.utils.zoning.connectoid.DirectedConnectoidAccessZoneEntry;
import org.goplanit.utils.zoning.connectoid.TransferConnectoid;
import org.goplanit.utils.zoning.connectoid.TransferConnectoids;
import org.goplanit.utils.zoning.connectoid.ZoneConnectoidType;
import org.goplanit.zoning.Zoning;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Point;

/**
 * Class that takes on the responsibility of writing all PT XML based files for a given PLANit memory model
 *
 * <p>
 *   useful explanation of MATSim xml transit schedule format
 *   <a href="https://matsim.atlassian.net/wiki/spaces/MATPUB/pages/83099693/Transit+Tutorial?focusedCommentId=151191553">here</a>
 * </p>
 *
 * 
 * @author markr
 *
 */
class MatsimPtXmlWriter {
  
  /** Logger to use */
  private static final Logger LOGGER = Logger.getLogger(MatsimPtXmlWriter.class.getCanonicalName());

  /**
   * The label a MATSim transit line is named by and its routes are described by: the routed service's name and name
   * description joined, such as {@code 431,"City Martin Place to Glebe Point"}, so the label alone tells apart services
   * sharing a name
   *
   * @param routedService to label
   * @return the label, null when the routed service has neither a name nor a name description
   */
  private static String createLabel(RoutedService routedService) {
    return routedService.hasName() || routedService.hasNameDescription() ?
        routedService.getNameAndNameDescription() : null;
  }

  /** the zoning writer used for the MATSim pt component*/
  private final MatsimWriter<?> matsimWriter;
  
  /** track stats, owned by the writer this one writes for */
  private final MatsimPtWriterStats writerStats;

  /** track all id mappings by type of PLANit entity */
  private final PlanitComponentIdMappers componentIdMappers = new PlanitComponentIdMappers();

  /** has mapping from PLANit to MATSim stop facility ids */
  private final MatsimStopFacilityIdHelper stopFacilityIdHelper;

  /* internal flag to avoid unnecessary repeat of warnings */
  private boolean loggedFrequencyTripWarning;

  /**
   * Find the link segment of a route's first stop facility, the one its MATSim route starts on. A stop's facilities
   * are on link segments going into the stop's node, see {@link MatsimStopFacilityIdHelper}. In order of preference:
   * <ol>
   *   <li>for a train, tram or metro, the link segment going into the stop along which the trips of its own line that
   *   end at this stop arrive, when they all arrive along the same one of the link segments below;</li>
   *   <li>a link segment going into the stop from behind, so the vehicle carries straight on into the first leg
   *   without turning back, the first of them in the order of the stop node's link segments;</li>
   *   <li>the other direction of the first leg's first link segment, so the vehicle turns back at the stop;</li>
   *   <li>for a train, tram or ferry, a link segment from behind that no trip of its mode uses;</li>
   *   <li>the first leg's own first link segment, for a stop with nothing going into its node, as at the start of a
   *   route with only a way out: its facility stays on that link segment, and MATSim serves it at that link segment's
   *   end.</li>
   * </ol>
   * Only link segments with a stop facility for the mode are taken.
   * <p>
   * Why: in MATSim a stop sits at the end of its facility's link, and a route starts on its first stop's link. The
   * vehicle is placed at the end of that link, so it never drives it: the choice only says which way the vehicle faces
   * before it leaves, and it is made from the route's own first leg and line. A train, tram or metro most likely starts
   * as one of the trips of its own line that end at this stop, so it starts where they arrive: going back the way they
   * came at the end of a line, or carrying on. The timetable does not say which trip a train runs next, so its line's
   * trips stand in for that. Ferries are left out: at a wharf on open water, the few trips of a line ending there would
   * turn every trip of that line starting there around. Otherwise carrying straight on is the normal case. A bus turns
   * back only where its stop is on the far side of the road and nowhere else. A train, tram or ferry can only arrive
   * from behind along track or water that its trips use: the model has no vehicles running empty, so nothing arrives
   * along sidings, a dead end or the track beyond the platform at the end of a line. Where that is all there is behind
   * the stop, the route starts by turning back, as a train does at a terminus such as Bondi Junction.
   * </p>
   *
   * @param mode of the routed service
   * @param firstLinkSegment of the trip schedule's first leg
   * @param linkSegmentsUsedByTrips the link segments the trips of this mode run along, only looked at for a train, tram
   *                                or ferry
   * @param linkSegmentsTripsOfLineEndOn the link segments the trips of the routed service's own line end on, only
   *                                     looked at for a train, tram or metro
   * @return the link segment, null when the first stop has no stop facility the vehicle can use
   */
  private EdgeSegment findFirstStopFacilityLinkSegment(
      final Mode mode,
      final EdgeSegment firstLinkSegment,
      final Set<LinkSegment> linkSegmentsUsedByTrips,
      final Set<LinkSegment> linkSegmentsTripsOfLineEndOn) {
    var stopNode = firstLinkSegment.getUpstreamVertex();
    var otherDirection = firstLinkSegment.getOppositeDirectionSegment();
    /* the vehicle can arrive along a link segment, unless it is a train, tram or ferry and no trip of its mode
     * uses it */
    Predicate<EdgeSegment> canArriveAlong =
        linkSegment -> !mode.isRailOrWaterMode() || linkSegmentsUsedByTrips.contains(linkSegment);
    /* the ways into the stop from behind, with a stop facility, split by whether the vehicle can arrive along them */
    var waysInFromBehind = EdgeSegmentUtils.findEdgeSegmentsOneAllowedTurnAway(firstLinkSegment, true,
            (wayIn, first) -> wayIn != otherDirection && stopFacilityIdHelper.hasStopFacilityId(stopNode, wayIn, mode))
        .stream()
        .collect(Collectors.partitioningBy(canArriveAlong));
    var inOrderOfPreference = new ArrayList<>(waysInFromBehind.get(true));
    if (otherDirection != null && stopFacilityIdHelper.hasStopFacilityId(stopNode, otherDirection, mode)) {
      inOrderOfPreference.add(otherDirection);
    }
    inOrderOfPreference.addAll(waysInFromBehind.get(false));
    /* a train, tram or metro starts where the trips of its own line ending here arrive, when that is one place */
    var whereTheLineEndsHere = inOrderOfPreference.stream()
        .filter(linkSegmentsTripsOfLineEndOn::contains)
        .collect(Collectors.toList());
    if (mode.isRailMode() && whereTheLineEndsHere.size() == 1) {
      return whereTheLineEndsHere.get(0);
    }
    if (!inOrderOfPreference.isEmpty()) {
      return inOrderOfPreference.get(0);
    }
    /* a stop with nothing going into its node keeps its facility on the link segment leaving it */
    return stopFacilityIdHelper.hasStopFacilityId(stopNode, firstLinkSegment, mode) ? firstLinkSegment : null;
  }

  /**
   * The link segment arriving at the first stop after the first of a trip schedule that has no stop facility on it
   *
   * @param mode of the routed service
   * @param tripSchedule to check
   * @return the last link segment of the leg arriving at that stop, null when every later stop has a stop facility
   */
  private EdgeSegment findLaterStopLinkSegmentWithoutFacility(final Mode mode, final RoutedTripSchedule tripSchedule) {
    for (var timing : tripSchedule) {
      var lastLinkSegment = timing.getParentLegSegment().getLastPhysicalLinkSegment();
      if (!stopFacilityIdHelper.hasStopFacilityId(lastLinkSegment.getDownstreamVertex(), lastLinkSegment, mode)) {
        return lastLinkSegment;
      }
    }
    return null;
  }

  /**
   * persisting MATSim transit route's route profile stop
   *
   * @param xmlWriter            to use
   * @param stopFacilityId       of the stop
   * @param relLegTiming         whose dwell time sets the departure offset
   * @param cumulativeTravelTime to reach this stop
   * @param servicesSettings     to use
   * @throws XMLStreamException when error
   */
  private void writeMatsimRouteProfileStop(
      final XMLStreamWriter xmlWriter,
      final long stopFacilityId,
      final RelativeLegTiming relLegTiming,
      final LocalTime cumulativeTravelTime,
      final MatsimPtServicesWriterSettings servicesSettings) throws XMLStreamException {

    /* stop */
    PlanitXmlWriterUtils.writeEmptyElement(xmlWriter, MatsimTransitElements.STOP, matsimWriter.getIndentLevel());

    /* top ref id */
    xmlWriter.writeAttribute(MatsimTransitAttributes.REF_ID, String.valueOf(stopFacilityId));

    /* arrivalOffset */
    // todo: time should be using seconds of day and then use LocalTimeUtils.formatHhMmSs to support beyond 24h format
    xmlWriter.writeAttribute(
        MatsimTransitAttributes.ARRIVAL_OFFSET, cumulativeTravelTime.format(MatsimWriter.HHmmssFormat));

    /* departureOffset */
    // todo: time should be using seconds of day and then use LocalTimeUtils.formatHhMmSs to support beyond 24h format
    xmlWriter.writeAttribute(MatsimTransitAttributes.DEPARTURE_OFFSET,
        cumulativeTravelTime.plusNanos(relLegTiming.getDwellTime().toNanoOfDay()).format(MatsimWriter.HHmmssFormat));

    /* awaitDeparture */
    xmlWriter.writeAttribute(MatsimTransitAttributes.AWAIT_DEPARTURE,
        String.valueOf(servicesSettings.isAwaitDepartures()));
    PlanitXmlWriterUtils.writeNewLine(xmlWriter);
  }

  /**
   * persisting MATSim transit route's route profile ( PLANit trip schedule of a routed service), each stop having a
   * stop facility
   *
   * @param xmlWriter                    to use
   * @param mode                         of the routed service the schedule belongs to
   * @param tripSchedule                 to persist
   * @param firstStopFacilityLinkSegment the first stop's stop facility is on
   * @param servicesSettings             to use
   * @throws XMLStreamException when error
   */
  private void writeMatsimRouteProfile(
      final XMLStreamWriter xmlWriter,
      final Mode mode,
      final RoutedTripSchedule tripSchedule,
      final EdgeSegment firstStopFacilityLinkSegment,
      final MatsimPtServicesWriterSettings servicesSettings) throws XMLStreamException {

    /* routeProfile*/
    matsimWriter.writeStartElementNewLine(xmlWriter, MatsimTransitElements.ROUTE_PROFILE, true);

    boolean first = true;
    LocalTime cumulativeTravelTime = LocalTime.MIN;
    for(var timing : tripSchedule){
      if(first){
        var stopNode = timing.getParentLegSegment().getFirstPhysicalLinkSegment().getUpstreamVertex();
        writeMatsimRouteProfileStop(xmlWriter,
            stopFacilityIdHelper.getStopFacilityId(stopNode, firstStopFacilityLinkSegment, mode),
            timing, cumulativeTravelTime, servicesSettings);
        first = false;
      }
      cumulativeTravelTime =
          cumulativeTravelTime.plusNanos(
              timing.getDwellTime().toNanoOfDay()).plusNanos(timing.getDuration().toNanoOfDay());
      var lastLinkSegment = timing.getParentLegSegment().getLastPhysicalLinkSegment();
      writeMatsimRouteProfileStop(xmlWriter,
          stopFacilityIdHelper.getStopFacilityId(lastLinkSegment.getDownstreamVertex(), lastLinkSegment, mode),
          timing, cumulativeTravelTime, servicesSettings);
    }

    matsimWriter.writeEndElementNewLine(xmlWriter, true);
  }

  /**
   * persisting a link of a MATSim transit route
   *
   * @param xmlWriter   to use
   * @param linkSegment to persist as link
   * @throws XMLStreamException when error
   */
  private void writeMatsimRouteLinkRef(XMLStreamWriter xmlWriter, EdgeSegment linkSegment) throws XMLStreamException {
    PlanitXmlWriterUtils.writeEmptyElement(xmlWriter, MatsimTransitElements.LINK, matsimWriter.getIndentLevel());
    xmlWriter.writeAttribute(
        MatsimTransitAttributes.REF_ID,
        componentIdMappers.getNetworkIdMappers().getMacroscopicLinkSegmentIdMapper().apply(
            (MacroscopicLinkSegment) linkSegment));
    PlanitXmlWriterUtils.writeNewLine(xmlWriter);
  }

  /**
   * persisting MATSim transit route's route links: the link of the first stop's stop facility, then the physical link
   * segments of the trip schedule's legs, so the route starts where its first stop is served
   *
   * @param xmlWriter                    to use
   * @param tripSchedule                 to persist
   * @param firstStopFacilityLinkSegment the first stop's stop facility is on
   * @throws XMLStreamException when error
   */
  private void writeMatsimRouteLinkRefs(
      final XMLStreamWriter xmlWriter,
      final RoutedTripSchedule tripSchedule,
      final EdgeSegment firstStopFacilityLinkSegment) throws XMLStreamException {

    /* route*/
    matsimWriter.writeStartElementNewLine(xmlWriter, MatsimTransitElements.ROUTE, true);

    /* the vehicle starts on its first stop's link, so MATSim serves that stop, which it does only on the stop's link */
    var firstLinkSegment = tripSchedule.getFirstRelativeLegTiming().getParentLegSegment().getFirstPhysicalLinkSegment();
    if (firstStopFacilityLinkSegment != firstLinkSegment) {
      writeMatsimRouteLinkRef(xmlWriter, firstStopFacilityLinkSegment);
    }
    for(var timing : tripSchedule){
      /* only extract the underlying physical link segments for MATSim */
      for(var physicalSegment : timing.getParentLegSegment().getPhysicalParentSegments()){
        writeMatsimRouteLinkRef(xmlWriter, physicalSegment);
      }
    }

    matsimWriter.writeEndElementNewLine(xmlWriter, true);
  }

  /**
   * Write route departure time.
   * todo: add reference to vehicles --> requires additional work in generating these files.
   *
   * @param xmlWriter to use
   * @param departureIndex index to use
   * @param departureTime  to use
   */
  private void writeRouteDepartureTime(XMLStreamWriter xmlWriter, int departureIndex, ExtendedLocalTime departureTime) {
    /* departure*/
    try{
      PlanitXmlWriterUtils.writeEmptyElement(xmlWriter, MatsimTransitElements.DEPARTURE, matsimWriter.getIndentLevel());
      xmlWriter.writeAttribute(MatsimAttributes.ID, String.valueOf(departureIndex));
      xmlWriter.writeAttribute(MatsimTransitAttributes.DEPARTURE_TIME, departureTime.toString());
      PlanitXmlWriterUtils.writeNewLine(xmlWriter);
      //todo: vehicleRefId --> based on settings we should be able to map thiscatch
    }catch(Exception e){
      LOGGER.severe("Unable to write route departure time");
      throw new PlanItRunTimeException(e.getMessage());
    }
  }

  /**
   * persisting MATSim transit route ( PLANit trip schedule of a routed service), one per group of its trip schedules
   * with the same legs and leg timings, in the order of each group's first trip schedule
   * <p>
   * A group whose stops are not all served by a stop facility the vehicle can use is left out whole, with a warning,
   * and the routed service's other groups are written, so the transit line holds every route that can be written and
   * no route in part.
   * </p>
   *
   * @param xmlWriter               to use
   * @param networkSettings         to use
   * @param routedServicesLayer     to use
   * @param routedService           related to the schedule
   * @param tripsSchedule           to persist
   * @param linkSegmentsUsedByTrips the link segments the trips of the routed service's mode run along
   * @param servicesSettings        to use
   * @throws XMLStreamException when error
   */
  private void writeMatsimTransitRoute(
      XMLStreamWriter xmlWriter,
      MatsimNetworkWriterSettings networkSettings,
      RoutedServicesLayer routedServicesLayer,
      RoutedService routedService,
      RoutedTripsSchedule tripsSchedule,
      Set<LinkSegment> linkSegmentsUsedByTrips,
      MatsimPtServicesWriterSettings servicesSettings) throws XMLStreamException {

    var modeMapping = networkSettings.collectActivatedPlanitModeToMatsimModeMapping(
        (MacroscopicNetworkLayerImpl) routedServicesLayer.getParentLayer().getParentNetworkLayer());
    String routedServiceId =
        componentIdMappers.getRoutedServicesIdMapper().getRoutedServiceRefIdMapper().apply(routedService);

    var mappedMode = modeMapping.get(routedService.getMode());
    if(StringUtils.isNullOrBlank(mappedMode)){
      LOGGER.warning(String.format("no mapped MATSim mode found for PLANit mode %s, ignore",
          routedService.getMode().getName()));
      return;
    }

    /* in MATSim we cannot have a single schedule with different underlying physical routes or stop timings,
     * so we must group schedules differently, namely group by the same physical routing and leg timings.
     */
    Map<List<RelativeLegTiming>, List<RoutedTripSchedule>> tripScheduleGroupedByLegTimings =
        tripsSchedule.groupByRelativeLegTimings();

    /* a train, tram or metro starts where the trips of its own line ending at its first stop arrive, see
     * findFirstStopFacilityLinkSegment, so gather where this line's trips end once */
    Set<LinkSegment> linkSegmentsTripsOfLineEndOn =
        routedService.getMode().isRailMode() ? routedService.getTripInfo().collectLinkSegmentsTripsEndOn() : Set.of();

    int uniqueReltimingSeqCounter = 0; // serves as id for MATSim routes within the service
    for(var tripScheduleList : tripScheduleGroupedByLegTimings.values()){

      /* group by departure time, which one should hope leads to exactly a SINGLE entry per departure times key,
       * if not then, there duplicate entries in the PLANit memory model */
      var scheduleByDepartureTimes =
          tripScheduleList.stream().collect(Collectors.groupingBy(
              rts -> rts.getDepartures().stream().map(
                  RoutedTripDeparture::getDepartureTime).collect(Collectors.toList())));

      /* now order by departure time and unpack the groupby list, so we can process them in order */
      TreeSet<ExtendedLocalTime> orderedDepartureTimes = new TreeSet<>();
      for(var entry : scheduleByDepartureTimes.entrySet()) {
        entry.getKey().forEach( depTime -> {
          var added = orderedDepartureTimes.add(depTime);
          if(entry.getValue().size()>1) LOGGER.warning(
              String.format("Multiple routedTripSchedules with identical servicelegs-departure time (%s), " +
                      "routed service %s (ext id: %s, %s) trips [%s]. Ignoring duplicates (pre-filter by day, " +
                      "or invalid GTFS source?)",
                  depTime.toString(), routedServiceId, routedService.getExternalId(), routedService.getMode().getName(),
                  entry.getValue().stream().map(
                      e -> e.hasExternalId() ? e.getExternalId() : "").collect(Collectors.joining(","))));
        });
      }

      /* in MATSim we now create a new route for all transit schedules with #departure times and THE
       * EXACT SAME LEG TIMINGS*/
      var referenceSchedule = scheduleByDepartureTimes.values().stream().findFirst().get().get(0);

      /* every stop needs a stop facility the vehicle can use, otherwise the route is left out whole */
      if(!referenceSchedule.streamRelativeLegTimings().allMatch(
          timing -> timing.hasParentLegSegment() && timing.getParentLegSegment().hasPhysicalParentSegments())){
        LOGGER.warning(String.format("IGNORE: Found PLANit relative leg timing with missing service leg segment or " +
            "missing underlying physical link segments, transit route of transitLine %s left out", routedServiceId));
        writerStats.incrementTransitRoutesSkipped();
        continue;
      }
      var firstLinkSegment =
          referenceSchedule.getFirstRelativeLegTiming().getParentLegSegment().getFirstPhysicalLinkSegment();
      var firstStopFacilityLinkSegment =
          findFirstStopFacilityLinkSegment(
              routedService.getMode(), firstLinkSegment, linkSegmentsUsedByTrips, linkSegmentsTripsOfLineEndOn);
      var linkSegmentWithoutFacility = firstStopFacilityLinkSegment == null ? firstLinkSegment :
          findLaterStopLinkSegmentWithoutFacility(routedService.getMode(), referenceSchedule);
      if(linkSegmentWithoutFacility != null){
        LOGGER.warning(String.format("No stop facility id registered for PLANit leg timing stop at access link " +
                "segment %s, transit route of transitLine %s (trip %s) left out",
            ((MacroscopicLinkSegment) linkSegmentWithoutFacility).getXmlId(), routedServiceId,
            referenceSchedule.hasExternalId() ? referenceSchedule.getSplitExternalId()[0] :
                referenceSchedule.getXmlId()));
        writerStats.incrementTransitRoutesSkipped();
        continue;
      }
      ++uniqueReltimingSeqCounter;

      /* transitRoute*/
      matsimWriter.writeStartElement(xmlWriter, MatsimTransitElements.TRANSIT_ROUTE, true);

      /*id */
      // we can't use schedule id because a PLANit schedule might occur in multiple places due to its higher flexibility
      xmlWriter.writeAttribute(MatsimAttributes.ID, String.valueOf(uniqueReltimingSeqCounter));
      PlanitXmlWriterUtils.writeNewLine(xmlWriter);

      /* transportMode */
      PlanitXmlWriterUtils.writeElementWithValueWithNewLine(
          xmlWriter, MatsimTransitElements.TRANSPORT_MODE, mappedMode ,matsimWriter.getIndentLevel());
      writerStats.incrementTransitRoutesWritten(mappedMode);

      /* description */
      var label = createLabel(routedService);
      if(label != null) {
        PlanitXmlWriterUtils.writeElementWithValueWithNewLine(
            xmlWriter, MatsimTransitElements.DESCRIPTION, label, matsimWriter.getIndentLevel());
      }

      /* routeProfile */
      writeMatsimRouteProfile(
          xmlWriter, routedService.getMode(), referenceSchedule, firstStopFacilityLinkSegment, servicesSettings);

      /* route */
      writeMatsimRouteLinkRefs(xmlWriter, referenceSchedule, firstStopFacilityLinkSegment);

      /* departures */
      {
        int departureIndex = 1;
        matsimWriter.writeStartElement(xmlWriter, MatsimTransitElements.DEPARTURES, true);
        PlanitXmlWriterUtils.writeNewLine(xmlWriter);
        for(var departuretime : orderedDepartureTimes){
          writeRouteDepartureTime(xmlWriter, ++departureIndex, departuretime);
        };
        matsimWriter.writeEndElementNewLine(xmlWriter, true);
      }

      matsimWriter.writeEndElementNewLine(xmlWriter, true);
    }
  }

  /**
   * persisting MATSim transit lines
   *
   * @param xmlWriter               to use
   * @param networkSettings         to use
   * @param routedServicesLayer     to use
   * @param routedService           to persist
   * @param linkSegmentsUsedByTrips the link segments the trips of the routed service's mode run along
   * @param servicesSettings        to use
   */
  private void writeMatsimTransitLine(
      XMLStreamWriter xmlWriter,
      MatsimNetworkWriterSettings networkSettings,
      RoutedServicesLayer routedServicesLayer,
      RoutedService routedService,
      Set<LinkSegment> linkSegmentsUsedByTrips,
      MatsimPtServicesWriterSettings servicesSettings) {

    if(!routedService.getTripInfo().hasScheduleBasedTrips() && !loggedFrequencyTripWarning){
      LOGGER.warning("Found frequency based PLANit routed services. These are ignored in persisting " +
          "MATSim transit lines due to absence of schedule");
      loggedFrequencyTripWarning = true;
      return;
    }

    try {
      /* transitLine*/
      matsimWriter.writeStartElement(xmlWriter, MatsimTransitElements.TRANSIT_LINE, true);
      writerStats.incrementTransitLinesWritten();

      /*id */
      xmlWriter.writeAttribute(MatsimAttributes.ID,
              componentIdMappers.getRoutedServicesIdMapper().getRoutedServiceRefIdMapper().apply(routedService));

      /* name */
      var label = createLabel(routedService);
      if(label != null){
        xmlWriter.writeAttribute(MatsimAttributes.NAME, label);
      }

      PlanitXmlWriterUtils.writeNewLine(xmlWriter);

      /* transitRoute (PLANit trip schedule) */
      writeMatsimTransitRoute(
          xmlWriter,
          networkSettings,
          routedServicesLayer,
          routedService,
          routedService.getTripInfo().getScheduleBasedTrips(),
          linkSegmentsUsedByTrips,
          servicesSettings);

      matsimWriter.writeEndElementNewLine(xmlWriter, true /* undo indentation */ ); // transit schedule
    } catch (XMLStreamException e) {
      LOGGER.severe(e.getMessage());
      throw new PlanItRunTimeException("Error while writing MATSim transitLine XML element");
    }
  }

  /**
   * write the transit lines which we extract from the PLANit routed services
   *
   * @param xmlWriter        to use
   * @param networkSettings  to use
   * @param routedServices   to use
   * @param servicesSettings to use
   */
  private void writeMatsimTransitLines(
      XMLStreamWriter xmlWriter,
      MatsimNetworkWriterSettings networkSettings,
      RoutedServices routedServices,
      MatsimPtServicesWriterSettings servicesSettings) {

    /* make every activated mapped mode countable, so one carrying no routes is still reported */
    var activatedMatsimModes = new TreeSet<String>();
    routedServices.getLayers().forEach( layer ->
        activatedMatsimModes.addAll(networkSettings.collectActivatedPlanitModeToMatsimModeMapping(
            (MacroscopicNetworkLayerImpl) layer.getParentLayer().getParentNetworkLayer()).values()));
    writerStats.prepareRouteModes(activatedMatsimModes);

    routedServices.getLayers().streamSortedBy(RoutedServicesLayer::getId).forEach(routedServicesLayer -> {

      var supportedModes = routedServicesLayer.getSupportedModes();
      if(supportedModes == null){
        LOGGER.warning(String.format("IGNORE routed service layer %s has no supported modes",
            routedServicesLayer.getXmlId()));
        return;
      }

      supportedModes.stream().sorted(Comparator.comparingLong(Mode::getId)).forEach( mode -> {
        var servicesByMode = routedServicesLayer.getServicesByMode(mode);
        if(servicesByMode.isEmpty()){
          return;
        }

        /* a train, tram or ferry can only arrive at its first stop along track or water its trips use, see
         * findFirstStopFacilityLinkSegment, so gather those link segments once for the mode */
        Set<LinkSegment> linkSegmentsUsedByTrips =
            mode.isRailOrWaterMode() ? servicesByMode.collectLinkSegmentsUsedByTrips() : Set.of();
        servicesByMode.streamSortedBy(RoutedService::getId).forEach( service -> {
            writeMatsimTransitLine(
                xmlWriter, networkSettings, routedServicesLayer, service, linkSegmentsUsedByTrips, servicesSettings);
        }); // services

      }); // mode

    }); // layer

  }
    

  /**
   * write the transit stops (stop facilities) which we extract from the planit directed connectoids
   *
   * @param xmlWriter            to use
   * @param zoning               to use
   * @param zoningWriterSettings to use
   */
  private void writeMatsimTransitStops(
      XMLStreamWriter xmlWriter, Zoning zoning, MatsimZoningWriterSettings zoningWriterSettings) {
    try {
      matsimWriter.writeStartElementNewLine(xmlWriter,MatsimTransitElements.TRANSIT_STOPS, true /* add indentation*/);
           
      /* directed connectoids as stop facilities */      
      writeMatsimStopFacilities(xmlWriter, zoning.getTransferConnectoids(), zoningWriterSettings);
                  
      matsimWriter.writeEndElementNewLine(xmlWriter, true /* undo indentation */ ); // transit schedule
    } catch (XMLStreamException e) {
      LOGGER.severe(e.getMessage());
      throw new PlanItRunTimeException("Error while writing MATSim transitStops XML element");
    }
  }

  /**
   * write the stop facilities based on the available planit transfer connectoids
   *
   * @param xmlWriter            to use
   * @param transferConnectoids  to convert to stop facilities
   * @param zoningWriterSettings to use
   */
  private void writeMatsimStopFacilities(
      XMLStreamWriter xmlWriter,
      TransferConnectoids transferConnectoids,
      MatsimZoningWriterSettings zoningWriterSettings){

    /* a stop at the start of its access link segment may share its facility with another stop at its node */
    var writtenStopFacilityIds = new HashSet<Long>();
    transferConnectoids.streamSortedBy(TransferConnectoid::getId).forEach( transferConnectoid -> {
      transferConnectoid.getAccessZoneEntriesStream(ZoneConnectoidType.PT_VEHICLE_STOP).forEach(ae -> {
        writeMatsimStopFacilitiesForAccessZoneEntry(xmlWriter, transferConnectoid,
            (DirectedConnectoidAccessZoneEntry) ae, zoningWriterSettings, writtenStopFacilityIds);
        writerStats.incrementStopFacilitiesWritten();
      });
    });

  }

  /**
   * write the stop facility based on the available planit transfer connectoids
   *
   * @param xmlWriter            to use
   * @param transferConnectoid   to convert to stop facility
   * @param stopLocationEntry    of connectoid that is the stop facility
   * @param zoningWriterSettings to use
   * @param writtenStopFacilityIds the stop facilities written so far, each written once, this entry's added
   */
  private void writeMatsimStopFacilitiesForAccessZoneEntry(
      XMLStreamWriter xmlWriter,
      TransferConnectoid transferConnectoid,
      DirectedConnectoidAccessZoneEntry stopLocationEntry,
      MatsimZoningWriterSettings zoningWriterSettings,
      Set<Long> writtenStopFacilityIds) {

    if(!stopLocationEntry.hasExplicitlyAllowedModes()){
      LOGGER.warning(String.format("Expected explicitly listed mode for PLANit pt stop location, but found none for" +
          " connectoid (%s), skip and verify correctness", transferConnectoid.getIdsAsString()));
      return;
    }

    var node = transferConnectoid.getReferenceVertex();
    for(var mode : stopLocationEntry.getExplicitlyAllowedModes()){
      for(var stopFacilityLinkSegment :
          stopFacilityIdHelper.collectStopFacilityLinkSegments(node, stopLocationEntry.getAccessLinkSegments(), mode)){

        long stopFacilityId = stopFacilityIdHelper.getStopFacilityId(node, stopFacilityLinkSegment, mode);
        if(!writtenStopFacilityIds.add(stopFacilityId)){
          continue;
        }
        if(!stopFacilityLinkSegment.isDownstreamVertex(node)){
          LOGGER.warning(String.format("Stop of connectoid %s is at the start of link segment %s and nothing going " +
                  "into its node permits mode %s: MATSim serves its stop facility %d at that link segment's end",
              transferConnectoid.getIdsAsString(), ((MacroscopicLinkSegment) stopFacilityLinkSegment).getXmlId(),
              mode.getName(), stopFacilityId));
        }
        try {
          PlanitXmlWriterUtils.writeEmptyElement(
              xmlWriter, MatsimTransitElements.STOP_FACILITY, matsimWriter.getIndentLevel());

          /* attributes  of element*/
          {

            xmlWriter.writeAttribute(MatsimAttributes.ID, String.valueOf(stopFacilityId));

            /* We use the indicated vertex of the access link segment as the stop location */
            var stopFacilityPhysicalReferenceNode = transferConnectoid.getReferenceVertex();
            Point stopFacilityLocation = stopFacilityPhysicalReferenceNode.getPosition();

            Coordinate nodeCoordinate = matsimWriter.extractDestinationCrsCompatibleCoordinate(stopFacilityLocation);
            if(nodeCoordinate != null) {
              /* X */
              xmlWriter.writeAttribute(
                  MatsimTransitAttributes.X, matsimWriter.getSettings().getDecimalFormat().format(nodeCoordinate.x));
              /* Y */
              xmlWriter.writeAttribute(
                  MatsimTransitAttributes.Y, matsimWriter.getSettings().getDecimalFormat().format(nodeCoordinate.y));
              /* Z coordinate (v2) not supported */
            }

            /* LINK REF ID */
            xmlWriter.writeAttribute( MatsimTransitAttributes.LINK_REF_ID,
                componentIdMappers.getNetworkIdMappers().getMacroscopicLinkSegmentIdMapper().apply(
                    (MacroscopicLinkSegment) stopFacilityLinkSegment));

            /* NAME - based on the transfer zone names if any */
            String stopFacilityName = null;
            if(stopLocationEntry.getAccessZone().hasName()) {
              stopFacilityName = stopLocationEntry.getAccessZone().getName();
            }
            if(stopFacilityName != null) {
              xmlWriter.writeAttribute(MatsimAttributes.NAME, stopFacilityName);
            }

            /* STOP_AREA_ID (v2) - not supported yet in MATSIM I believe, when it is, we can use our transfer zone
            groups to map these */

            /* IS_BLOCKING - unknown information in PLANit at this point */
            xmlWriter.writeAttribute(MatsimTransitAttributes.IS_BLOCKING,
                String.valueOf(zoningWriterSettings.isPtBlockingAtStopFacility()));
          }

          PlanitXmlWriterUtils.writeNewLine(xmlWriter);
        } catch (XMLStreamException e) {
          LOGGER.severe(e.getMessage());
          throw new PlanItRunTimeException("error while writing MATSim stopFacility element id:%d",
              transferConnectoid.getId());
        }

      }
    }
  }

  /**
   * Log some aggregate stats on the MATSim writer regarding the number of elements persisted
   */
  private void logWriterStats() {
    LOGGER.info(this.writerStats.toString());
  }

  /**
   * Write transit schedule file, but only with the stops for reference
   *
   * @param zoning to collect stops from
   * @param zoningWriterSettings to use
   */
  protected void writeXmlTransitScheduleFileStopsOnly(
      Zoning zoning,
      MatsimZoningWriterSettings zoningWriterSettings) {
    writeXmlTransitScheduleFile(
        zoning, zoningWriterSettings, null, null, null);
  }

  /** Starting point for persisting the MATSim transit schedule file (infrastructure, e.g., stops and stations, only)
   *
   * @param zoning to extract information to persist from
   * @param zoningWriterSettings to use
   * @param routedServices to extract information to persist from (if not null)
   * @param routedServicesSettings to use
   * @param networkSettings to use, containing for example the mode mapping information required when writing
   *                        schedules
   */
  protected void writeXmlTransitScheduleFile(
      Zoning zoning,
      MatsimZoningWriterSettings zoningWriterSettings,
      RoutedServices routedServices,
      MatsimPtServicesWriterSettings routedServicesSettings,
      MatsimNetworkWriterSettings networkSettings) {
    PlanItRunTimeException.throwIfNull(zoning,
        "Unable to persist MATSim transit schedule file when PLANit zoning object is null");

    /* prep */
    componentIdMappers.populateMissingIdMappers(matsimWriter.getIdMapperType());
    writerStats.reset();

    Path matsimNetworkPath =
        Paths.get(matsimWriter.getSettings().getOutputDirectory(),
            matsimWriter.getSettings().getFileName().concat(MatsimWriter.DEFAULT_FILE_NAME_EXTENSION));
    Pair<XMLStreamWriter,Writer> xmlFileWriterPair = PlanitXmlWriterUtils.createXMLWriter(
        matsimNetworkPath, matsimWriter.getSettings().isWriteAsGZip());

    try {
      /* start */
      PlanitXmlWriterUtils.startXmlDocument(xmlFileWriterPair.first(), MatsimZoningWriter.TRANSIT_SCHEDULE_DOCTYPE);
      
      /* body */
      loggedFrequencyTripWarning = false;
      writeTransitScheduleXML(
          xmlFileWriterPair.first(),
          networkSettings,
          zoning,
          zoningWriterSettings,
          routedServices,
          routedServicesSettings);
      
    }catch (Exception e) {
      LOGGER.severe(e.getMessage());
      throw new PlanItRunTimeException(
          String.format("Error while persisting MATSIM public transit schedule to %s", matsimNetworkPath));
    }finally {
      
      /* end */
      try {
        PlanitXmlWriterUtils.endXmlDocument(xmlFileWriterPair);
      }catch(Exception e) {
        LOGGER.severe("Unable to finalise XML document after PLANit exception");
      }
    }
    
    logWriterStats();
  }

  /**
   * convert the PLANit public transport infrastructure to MATSim transit schedule XML
   *
   * @param xmlWriter            to use
   * @param networkSettings      to use
   * @param zoning               to use
   * @param zoningWriterSettings to use
   * @param routedServices       to use
   * @param servicesSettings     to use
   */
  protected void writeTransitScheduleXML(
      XMLStreamWriter xmlWriter,
      MatsimNetworkWriterSettings
          networkSettings,
      Zoning zoning,
      MatsimZoningWriterSettings zoningWriterSettings,
      RoutedServices routedServices,
      MatsimPtServicesWriterSettings servicesSettings) {

    try {
      matsimWriter.writeStartElementNewLine(
          xmlWriter,MatsimTransitElements.TRANSIT_SCHEDULE, true /* add indentation*/);
      

      /* directed connectoids as stop facilities */
      writeMatsimTransitStops(xmlWriter, zoning, zoningWriterSettings);

      if(routedServices != null){
        writeMatsimTransitLines(xmlWriter, networkSettings, routedServices, servicesSettings);
      }
                  
      matsimWriter.writeEndElementNewLine(xmlWriter, true /* undo indentation */ ); // transit schedule
    } catch (XMLStreamException e) {
      LOGGER.severe(e.getMessage());
      throw new PlanItRunTimeException("error while writing MATSim transitSchedule XML element");
    }
  }

  /**
   * Constructor
   *
   * @param matsimWriter to use
   * @param stopFacilityIdHelper to use
   * @param writerStats to collect the statistics of this write on, owned by the writer this one writes for
   */
  public MatsimPtXmlWriter(
      final MatsimWriter<?> matsimWriter, MatsimStopFacilityIdHelper stopFacilityIdHelper,
      MatsimPtWriterStats writerStats) {
    this.matsimWriter = matsimWriter;
    this.stopFacilityIdHelper = stopFacilityIdHelper;
    this.writerStats = writerStats;
  }
}
