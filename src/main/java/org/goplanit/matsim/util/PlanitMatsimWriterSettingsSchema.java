package org.goplanit.matsim.util;

import org.goplanit.matsim.converter.MatsimIntermodalWriterSettings;
import org.goplanit.matsim.converter.MatsimPtServicesWriterSettings;
import org.goplanit.matsim.converter.MatsimZoningWriterSettings;
import org.goplanit.matsim.converter.demand.MatsimDiscreteDemandsWriterSettings;
import org.goplanit.matsim.converter.network.MatsimNetworkWriterSettings;
import org.goplanit.utils.settings.SettingsSchema;

/**
 * The layout of the MATSim writer settings sources: the keys every writer shares at the top level, then the section of
 * the writer's own type, or the section {@code intermodal} giving the settings of each writer the intermodal
 * writer holds
 * <p>
 * For example, a network writer's source and an intermodal writer's source naming it, the services writer's
 * keys inline:
 * </p>
 * <pre>
 * planitMatsimWriterSettings: 1
 * outputDirectory: out
 * country: Australia
 * writeAsGZip: false
 * network:
 *   fileName: roads
 *   minimumLinkLengthMeters: 2.5
 *
 * planitMatsimWriterSettings: 1
 * outputDirectory: out
 * intermodal:
 *   network: network_writer.yaml
 *   ptServices:
 *     awaitDepartures: true
 * </pre>
 * <p>
 * The keys every writer shares, on {@link PlanitMatsimWriterSettings}, sit at the top level, so one source of those
 * keys alone serves every writer; a writer's own keys, its file name among them, sit in its section. The schema lists
 * the sections, one class each, which extend the class giving the header or, for the intermodal writer, lie outside
 * it, so it lives apart from that class.
 * </p>
 *
 * @author markr
 */
public final class PlanitMatsimWriterSettingsSchema {

  /** Not instantiable, everything is static */
  private PlanitMatsimWriterSettingsSchema() {
  }

  /** the schema of every MATSim writer settings source */
  public static final SettingsSchema SCHEMA = new SettingsSchema(MatsimNetworkWriterSettings.class,
      MatsimZoningWriterSettings.class, MatsimPtServicesWriterSettings.class, MatsimDiscreteDemandsWriterSettings.class,
      MatsimIntermodalWriterSettings.class);
}
