package org.goplanit.matsim.util;

import org.goplanit.matsim.converter.demand.MatsimDiscreteDemandsWriterSettings;
import org.goplanit.matsim.converter.network.MatsimNetworkWriter;
import org.goplanit.matsim.converter.network.MatsimNetworkWriterSettings;
import org.goplanit.matsim.xml.MatsimAttributes;
import org.goplanit.matsim.xml.MatsimTransitAttributes;
import org.goplanit.matsim.xml.MatsimTransitElements;
import org.goplanit.test.PlanItTestHelper;
import org.goplanit.utils.misc.FileUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;
import org.xmlunit.matchers.CompareMatcher;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Utilities for asserting MATSim outputs for any testing related code
 */
public class MatsimAssertionUtils {

  private static Path pathOfNetworkFile(String theDir){
    return Path.of(
        theDir, MatsimNetworkWriterSettings.DEFAULT_NETWORK_FILE_NAME + ".xml").toAbsolutePath();
  }

  private static Path pathOfTransitScheduleFile(String theDir){
    return Path.of(
        theDir, MatsimNetworkWriterSettings.DEFAULT_TRANSIT_SCHEDULE_FILE_NAME + ".xml").toAbsolutePath();
  }

  private static Path pathOfNetworkGeometryFile(String theDir){
    return Path.of(theDir,
        MatsimNetworkWriter.DEFAULT_NETWORK_GEOMETRY_FILE_NAME +
            MatsimNetworkWriter.DEFAULT_NETWORK_GEOMETRY_FILE_NAME_EXTENSION).toAbsolutePath();
  }

  private static Path pathOfPtStopsFile(String theDir){
    return Path.of(theDir,
        MatsimNetworkWriter.DEFAULT_PT_STOPS_FILE_NAME +
            MatsimNetworkWriter.DEFAULT_PT_STOPS_FILE_NAME_EXTENSION).toAbsolutePath();
  }

  private static Path pathOfPlansFile(String theDir){
    return Path.of(
        theDir, MatsimDiscreteDemandsWriterSettings.DEFAULT_PLANS_FILE_NAME + ".xml").toAbsolutePath();
  }

  /**
   * The ref ids of the elements of a name within an element, in their order
   *
   * @param parent to look in
   * @param elementName of the elements
   * @return their ref ids
   */
  private static List<String> collectRefIds(Element parent, String elementName) {
    var elements = parent.getElementsByTagName(elementName);
    var refIds = new ArrayList<String>(elements.getLength());
    for (int index = 0; index < elements.getLength(); ++index) {
      refIds.add(((Element) elements.item(index)).getAttribute(MatsimTransitAttributes.REF_ID));
    }
    return refIds;
  }

  /**
   * check xml file content is similar
   * @param file1 to use
   * @param file2 to use
   * @throws IOException throw if error
   */
  private static void assertXmlFileContentSimilar(String file1, String file2) throws IOException {
    org.hamcrest.MatcherAssert.assertThat(
        /* xml unit functionality comparing the two files */
        FileUtils.parseUtf8FileContentAsString(file1),
        CompareMatcher.isSimilarTo(FileUtils.parseUtf8FileContentAsString(file2)));
  }

  /**
   * Read the transit schedule written in a directory
   *
   * @param resultDir holding the transit schedule
   * @return its document
   * @throws IOException when the transit schedule cannot be read
   */
  private static Document readTransitSchedule(String resultDir) throws IOException {
    try {
      var factory = DocumentBuilderFactory.newInstance();
      /* the schedule names MATSim's online document type, which is not needed to read it */
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      return factory.newDocumentBuilder().parse(pathOfTransitScheduleFile(resultDir).toFile());
    } catch (ParserConfigurationException | SAXException e) {
      throw new IOException(e);
    }
  }

  /** dummy constructor */
  private MatsimAssertionUtils(){}

  /**
   * check network geometry files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @return check result
   * @throws IOException throw if error
   */
  public static boolean isNetworkGeometryFilesSimilar(String resultDir, String referenceDir) throws IOException {
    String resultFile = pathOfNetworkGeometryFile(resultDir).toString();
    String referenceFile = pathOfNetworkGeometryFile(referenceDir).toString();

    return PlanItTestHelper.compareFilesExact(resultFile, referenceFile, true);
  }

  /**
   * check pt stops files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @return check result
   * @throws IOException throw if error
   */
  public static boolean isPtStopsFilesSimilar(String resultDir, String referenceDir) throws IOException {
    String resultFile = pathOfPtStopsFile(resultDir).toString();
    String referenceFile = pathOfPtStopsFile(referenceDir).toString();

    return PlanItTestHelper.compareFilesExact(resultFile, referenceFile, true);
  }

  /**
   * check network geometry files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @return check result
   * @throws IOException throw if error
   */
  public static boolean isNetworkGeometryFilesSimilar(Path resultDir, Path referenceDir) throws IOException {
    return isNetworkGeometryFilesSimilar(
        resultDir.toAbsolutePath().toString(), referenceDir.toAbsolutePath().toString());
  }

  /**
   * check pt stops files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @return check result
   * @throws IOException throw if error
   */
  public static boolean isPtStopsFilesSimilar(Path resultDir, Path referenceDir) throws IOException {
    return isPtStopsFilesSimilar(
        resultDir.toAbsolutePath().toString(), referenceDir.toAbsolutePath().toString());
  }

  /**
   * check network files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @throws IOException throw if error
   */
  public static void assertNetworkFilesSimilar(String resultDir, String referenceDir) throws IOException {
    String resultFile = pathOfNetworkFile(resultDir).toString();
    String referenceFile = pathOfNetworkFile(referenceDir).toString();

    assertXmlFileContentSimilar(resultFile, referenceFile);
  }

  /**
   * check network files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @throws IOException throw if error
   */
  public static void assertNetworkFilesSimilar(Path resultDir, Path referenceDir) throws IOException {
    assertNetworkFilesSimilar(resultDir.toAbsolutePath().toString(), referenceDir.toAbsolutePath().toString());
  }

  /**
   * check transit schedule files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @throws IOException throw if error
   */
  public static void assertTransitScheduleFilesSimilar(String resultDir, String referenceDir) throws IOException {
    String resultFile = pathOfTransitScheduleFile(resultDir).toString();
    String referenceFile = pathOfTransitScheduleFile(referenceDir).toString();

    assertXmlFileContentSimilar(resultFile, referenceFile);
  }

  /**
   * check plans files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @throws IOException throw if error
   */
  public static void assertPlansFilesSimilar(String resultDir, String referenceDir) throws IOException {
    String resultFile = pathOfPlansFile(resultDir).toString();
    String referenceFile = pathOfPlansFile(referenceDir).toString();

    assertXmlFileContentSimilar(resultFile, referenceFile);
  }

  /**
   * check transit schedule files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @throws IOException throw if error
   */
  public static void assertTransitScheduleFilesSimilar(Path resultDir, Path referenceDir) throws IOException {
    assertTransitScheduleFilesSimilar(resultDir.toAbsolutePath().toString(), referenceDir.toAbsolutePath().toString());
  }

  /**
   * check plans files are similar
   * @param resultDir to use
   * @param referenceDir to use
   * @throws IOException throw if error
   */
  public static void assertPlansFilesSimilar(Path resultDir, Path referenceDir) throws IOException {
    assertPlansFilesSimilar(resultDir.toAbsolutePath().toString(), referenceDir.toAbsolutePath().toString());
  }

  /**
   * Assert that each transit route of the transit schedule written in a directory holds the link of each of its stops'
   * facilities, in the order of its stops, from its first stop on
   * <p>
   * MATSim serves a stop only when the vehicle is on the stop facility's link and that stop is the next one, so a
   * route whose first stop is not on its links serves none of its stops. MATSim's
   * {@code TransitScheduleValidator#validateStopsOnNetworkRoute} checks the same, but needs MATSim to run it.
   * </p>
   *
   * @param resultDir holding the transit schedule
   * @throws IOException when the transit schedule cannot be read
   */
  public static void assertStopsAlongTransitRoutes(String resultDir) throws IOException {
    var schedule = readTransitSchedule(resultDir);
    var linkOfStopFacility = new HashMap<String, String>();
    var stopFacilities = schedule.getElementsByTagName(MatsimTransitElements.STOP_FACILITY);
    for (int index = 0; index < stopFacilities.getLength(); ++index) {
      var stopFacility = (Element) stopFacilities.item(index);
      linkOfStopFacility.put(stopFacility.getAttribute(MatsimAttributes.ID),
          stopFacility.getAttribute(MatsimTransitAttributes.LINK_REF_ID));
    }

    var transitLines = schedule.getElementsByTagName(MatsimTransitElements.TRANSIT_LINE);
    for (int lineIndex = 0; lineIndex < transitLines.getLength(); ++lineIndex) {
      var transitLine = (Element) transitLines.item(lineIndex);
      var transitRoutes = transitLine.getElementsByTagName(MatsimTransitElements.TRANSIT_ROUTE);
      for (int routeIndex = 0; routeIndex < transitRoutes.getLength(); ++routeIndex) {
        var transitRoute = (Element) transitRoutes.item(routeIndex);
        var links = collectRefIds(transitRoute, MatsimTransitElements.LINK);
        int position = 0;
        for (var stopFacilityId : collectRefIds(transitRoute, MatsimTransitElements.STOP)) {
          int found = links.subList(position, links.size()).indexOf(linkOfStopFacility.get(stopFacilityId));
          if (found < 0) {
            throw new AssertionError(String.format(
                "Stop facility %s of transit route %s of transit line %s is not found along the route's links",
                stopFacilityId, transitRoute.getAttribute(MatsimAttributes.ID),
                transitLine.getAttribute(MatsimAttributes.ID)));
          }
          position += found;
        }
      }
    }
  }

  /**
   * The links of each transit route of the transit schedule written in a directory, the routes in the order they are
   * written
   *
   * @param resultDir holding the transit schedule
   * @return per transit route its link ids, in order
   * @throws IOException when the transit schedule cannot be read
   */
  public static List<List<String>> collectTransitRouteLinks(String resultDir) throws IOException {
    var transitRoutes = readTransitSchedule(resultDir).getElementsByTagName(MatsimTransitElements.TRANSIT_ROUTE);
    var linksOfRoutes = new ArrayList<List<String>>(transitRoutes.getLength());
    for (int index = 0; index < transitRoutes.getLength(); ++index) {
      linksOfRoutes.add(collectRefIds((Element) transitRoutes.item(index), MatsimTransitElements.LINK));
    }
    return linksOfRoutes;
  }
}
