package org.goplanit.matsim.util;

import org.apache.commons.collections4.keyvalue.MultiKey;
import org.apache.commons.collections4.map.MultiKeyMap;
import org.goplanit.utils.graph.directed.DirectedVertex;
import org.goplanit.utils.graph.directed.EdgeSegment;
import org.goplanit.utils.mode.Mode;
import org.goplanit.utils.network.layer.physical.LinkSegmentUtils;
import org.goplanit.utils.network.layer.physical.Node;
import org.goplanit.utils.network.layer.physical.NodeUtils;
import org.goplanit.utils.zoning.connectoid.DirectedConnectoidAccessZoneEntry;
import org.goplanit.utils.zoning.connectoid.TransferConnectoid;
import org.goplanit.utils.zoning.connectoid.TransferConnectoids;
import org.goplanit.utils.zoning.connectoid.ZoneConnectoidType;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Helper class to generate and track mapping between PLANit and MATSim stop facilities
 * <p>
 * MATSim serves a stop at the end of its stop facility's link. A PLANit stop's node is usually at the end of its access
 * link segment, so the facility goes on that link segment. When the stop's node is at its start instead, the stop gets
 * a facility on each link segment going into its node that permits the mode, so MATSim serves it at its node and a
 * transit route arriving along any of them finds it. For example, a bus stop at node 1, at the start of 1-&gt;2 on the
 * one-way road 0-&gt;1-&gt;2, gets its facility on 0-&gt;1. Only a stop with nothing going into its node, as at the
 * start of a route with only a way out, keeps its facility on its access link segment, MATSim then serving it at that
 * link segment's end.
 * </p>
 */
public class MatsimStopFacilityIdHelper {

  private static final Logger LOGGER = Logger.getLogger(MatsimStopFacilityIdHelper.class.getCanonicalName());

  /**
   * The link segments a stop's facilities go on: its access link segment when that goes into the stop's node,
   * otherwise each link segment going into the node that permits the mode, the access link segment's own opposite
   * direction aside as that serves the other side of the road, and the access link segment itself when none does
   *
   * @param node of the stop
   * @param accessLinkSegment of the stop, going into or leaving its node
   * @param mode served
   * @return the link segments, by id
   */
  private static List<EdgeSegment> findStopFacilityLinkSegments(
      DirectedVertex node, EdgeSegment accessLinkSegment, Mode mode) {
    if (accessLinkSegment.isDownstreamVertex(node)) {
      return List.of(accessLinkSegment);
    }
    List<EdgeSegment> waysIn = NodeUtils.findEntryLinkSegments((Node) node,
        LinkSegmentUtils.permitsMode(mode).and(wayIn -> !wayIn.getParent().idEquals(accessLinkSegment.getParent())));
    return waysIn.isEmpty() ? List.of(accessLinkSegment) : waysIn;
  }

  /**  key: node, edgesegment, mode --> value id : note it is expected that for pt stops the mode
   * is always explicitly specified, zone does not matter because it is about the stop location if it allows access to
   * multiple stops from that link then so be it, we do not need to know for MATSim */
  private final AtomicLong idGenerator = new AtomicLong(0);
  private final MultiKeyMap<?, Long> stopFacilityIdTracking = new MultiKeyMap<>();

  /** key: node, access link segment, mode --&gt; value: the link segments the stop's facilities are on */
  private final MultiKeyMap<?, List<EdgeSegment>> stopFacilityLinkSegmentsTracking = new MultiKeyMap<>();

  /**
   * For each access segment we need its own stop facility id since matsim does not allow stops at nodes but always on
   * links, on the link segments of {@link #findStopFacilityLinkSegments(DirectedVertex, EdgeSegment, Mode)}
   *
   * @param entry planit stop location entry with one or more access segments
   */
  private void generateStopFacilityIds(TransferConnectoid connectoid, DirectedConnectoidAccessZoneEntry entry){
    var node = connectoid.getReferenceVertex();
    var allowedModes = entry.getExplicitlyAllowedModes();
    for(var mode : allowedModes) {
      entry.getAccessLinkSegments().forEach(accessSegment -> {
        var stopFacilityLinkSegments = findStopFacilityLinkSegments(node, accessSegment, mode);
        stopFacilityLinkSegmentsTracking.put(new MultiKey(node, accessSegment, mode), stopFacilityLinkSegments);
        for(var stopFacilityLinkSegment : stopFacilityLinkSegments) {
          if(!hasStopFacilityId(node, stopFacilityLinkSegment, mode)){
            stopFacilityIdTracking.put(
                new MultiKey(node, stopFacilityLinkSegment, mode), idGenerator.getAndIncrement());
          }
        }
      });
    }
  }

  /**
   * Constructor
   *
   * @param transferConnectoids to base stop facilities on
   */
  public MatsimStopFacilityIdHelper(TransferConnectoids transferConnectoids){

      transferConnectoids.streamSortedBy(TransferConnectoid::getId).forEach( transferConnectoid -> {
        transferConnectoid.getAccessZoneEntriesStream(ZoneConnectoidType.PT_VEHICLE_STOP).forEach(ae -> {

          if(!ae.hasExplicitlyAllowedModes()){
            LOGGER.warning(String.format("Expected explicitly listed mode for PLANit pt stop location, but found none " +
                "for connectoid (%s), skip and verify correctness", transferConnectoid.getIdsAsString()));
            return;
          }

          /* ID:
           * We map to tracked stop facility id based on link segment+node location. We can't use connectoid ids
           * because multiple connectoids might map to the same access link segment. We also cannot use transfer
           * zone ids because there, the same id might access multiple stop facilities (connectoids).
           * We also cannot use a service network node because either we might not have those (in case we are
           * persisting without services), or if we do, then we can have multiple incoming link segments leading
           * to a non-unique mapping to the underlying physical network which is required in a MATSim context.
           * The only option is to use generate them on-the-fly uniquely and track a mapping so we can
           * relate them back to the combination transfer zone - connectoid access entry
           */
          // (in theory more than one per entry as MATSim is per link and entry is on node with potentially multiple
          // entry links and/or modes
          generateStopFacilityIds(transferConnectoid, (DirectedConnectoidAccessZoneEntry) ae);
        });
      });
  }

  /** check for presence of MATSim stop facility id we created
   *
   * @param node to check
   * @param stopFacilityLinkSegment the stop facility would be on, see {@link #collectStopFacilityLinkSegments}
   * @param mode to check
   * @return true if present
   */
  public boolean hasStopFacilityId(DirectedVertex node, EdgeSegment stopFacilityLinkSegment, Mode mode){
    return stopFacilityIdTracking.containsKey(node, stopFacilityLinkSegment, mode);
  }

  /** obtain MATSim stop facility id we created, assuming it exists
   *
   * @param node to check
   * @param stopFacilityLinkSegment the stop facility is on, see {@link #collectStopFacilityLinkSegments}
   * @param mode to check
   * @return the id
   */
  public long getStopFacilityId(DirectedVertex node, EdgeSegment stopFacilityLinkSegment, Mode mode){
    return stopFacilityIdTracking.get(node, stopFacilityLinkSegment, mode);
  }

  /**
   * Collect the link segments the MATSim stop facilities of a stop's access link segments are on: each access link
   * segment itself, or for a stop at its start the link segments going into the stop's node, see the class javadoc
   *
   * @param node of the stop
   * @param accessLinkSegments of the stop
   * @param mode served
   * @return the link segments, each once, empty when the stop has no facility for the mode
   */
  public List<EdgeSegment> collectStopFacilityLinkSegments(
      DirectedVertex node, Collection<? extends EdgeSegment> accessLinkSegments, Mode mode){
    return accessLinkSegments.stream()
        .map(accessLinkSegment -> stopFacilityLinkSegmentsTracking.get(node, accessLinkSegment, mode))
        .filter(Objects::nonNull)
        .flatMap(List::stream)
        .distinct()
        .collect(Collectors.toList());
  }

}
