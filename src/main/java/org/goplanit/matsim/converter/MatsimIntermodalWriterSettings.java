package org.goplanit.matsim.converter;

import org.goplanit.converter.FileBasedConverterWriterSettings;
import org.goplanit.converter.intermodal.IntermodalWriterSettings;
import org.goplanit.matsim.converter.network.MatsimNetworkWriterSettings;
import org.goplanit.matsim.util.PlanitMatsimWriterSettings;
import org.goplanit.matsim.util.PlanitMatsimWriterSettingsSchema;
import org.goplanit.utils.exceptions.ProblemsRunTimeException;
import org.goplanit.utils.locale.CountryNames;
import org.goplanit.utils.misc.LoggingUtils;
import org.goplanit.utils.settings.SettingsSchema;
import org.goplanit.utils.settings.SettingsSource;
import org.goplanit.utils.settings.SettingsYamlLoader;
import org.goplanit.utils.settings.annotations.DelegatedToSyncedInternalSettingsKeys;
import org.goplanit.utils.settings.annotations.NestedSettingsKey;
import org.goplanit.utils.settings.annotations.SettingsHeader;
import org.goplanit.utils.settings.annotations.SettingsKeyLevel;
import org.goplanit.utils.settings.annotations.SettingsSection;

import java.text.DecimalFormat;
import java.util.List;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Settings specific to writing the intermodal related outputs in MATSim format, i.e., network and pt
 * infrastructure and/or services
 * <p>
 * It holds the settings of the three writers the intermodal writer uses: network, zoning and public transport
 * services. Its setters pass a value all three share, such as the output directory, to each of them.
 * </p>
 * <p>
 * Its settings file gives, at its top level, the keys every writer shares, applied to each of them, and in its section
 * {@code intermodal} each writer's own settings: a settings file relative to it, the keys of the writer's section, or
 * a list of both, applied in order, a later entry winning, such as
 * </p>
 * <pre>
 * planitMatsimWriterSettings: 1
 * outputDirectory: out
 * writeAsGZip: false
 * intermodal:
 *   network:
 *     fileName: roads
 *   ptServices: [services.yaml, {awaitDepartures: true}]
 * </pre>
 * <p>
 * A writer giving a shared key a value of its own, such as gzipping its file alone, does so in a file in its list. A
 * writer no key gives keeps its defaults but for the shared keys. Written out, it writes this one file when every
 * writer shares the values at the top level, otherwise its file and one file per writer next to it, named after its
 * own file followed by the key, such as {@code matsim_network.yaml} for {@code matsim.yaml}.
 * </p>
 *
 * @author markr
 *
 */
@SettingsHeader(key = "planitMatsimWriterSettings", version = 1)
@SettingsSection(key = "intermodal", level = SettingsKeyLevel.STANDARD,
    description = "The settings of the writers held, each a settings file relative to this file, "
        + "its keys, or a list of both")
public class MatsimIntermodalWriterSettings extends IntermodalWriterSettings {

  private static final Logger LOGGER = Logger.getLogger(MatsimIntermodalWriterSettings.class.getCanonicalName());
  
  /** the network and zoning settings to use in case we are writing without services */
  protected final MatsimNetworkWriterSettings networkSettings;

  /** zoning settings to use in case we do not have services but we do have pt infrastructure like platforms),
   * mutually exclusive to
   * ptServicesSettings */
  protected final MatsimZoningWriterSettings zoningSettings;

  /** the routed services settings to use, mutual exclusive to zoning settings */
  protected final MatsimPtServicesWriterSettings ptServicesSettings;

  /**
   * Constructor taking each of the nested settings
   *
   *  @param networkWriterSettings writer settings to use
   *  @param zoningWriterSettings writer settings to use
   * @param ptServicesSettings writer settings to use
   */
  protected MatsimIntermodalWriterSettings(
      final MatsimNetworkWriterSettings networkWriterSettings,
      final MatsimZoningWriterSettings zoningWriterSettings,
      final MatsimPtServicesWriterSettings ptServicesSettings) {
    this.networkSettings = networkWriterSettings;
    this.zoningSettings = zoningWriterSettings;
    this.ptServicesSettings = ptServicesSettings;
  }

  /**
   * {@inheritDoc}
   */
  @Override
  protected Stream<? extends FileBasedConverterWriterSettings> streamNestedSettings() {
    return Stream.of(networkSettings, zoningSettings, ptServicesSettings);
  }

  /**
   * Intermodal writer settings made from settings files, such as
   * <pre>
   * planitMatsimWriterSettings: 1
   * outputDirectory: out
   * intermodal:
   *   network:
   *     fileName: network
   *   ptServices: matsim_pt_services_writer.yaml
   * </pre>
   * <p>
   * The sources apply in order, a later one winning for a replacing key.
   * </p>
   *
   * @param sources in the order they apply
   * @return the settings
   * @throws ProblemsRunTimeException holding every problem found in the sources
   */
  public static MatsimIntermodalWriterSettings createFromYaml(List<SettingsSource> sources) {
    return new SettingsYamlLoader(PlanitMatsimWriterSettingsSchema.SCHEMA, sources)
        .create(MatsimIntermodalWriterSettings.class);
  }

  /**
   * Default constructor, using the global country
   */
  public MatsimIntermodalWriterSettings() {
    this(null, CountryNames.GLOBAL);
  }

  /**
   * Constructor
   *
   * @param outputDirectory to use
   * @param countryName to use
   */
  public MatsimIntermodalWriterSettings(final String outputDirectory, final String countryName) {
    this(
        outputDirectory,
        countryName,
        MatsimNetworkWriterSettings.DEFAULT_NETWORK_FILE_NAME,
        PlanitMatsimWriterSettings.DEFAULT_TRANSIT_SCHEDULE_FILE_NAME);
  }  
  
  /**
   * Constructor 
   * 
   * @param outputDirectory to use
   * @param countryName to use
   * @param networkOutputFileName to use
   * @param ptOutputFileName to use
   */
  public MatsimIntermodalWriterSettings(
      final String outputDirectory,
      final String countryName,
      final String networkOutputFileName,
      final String ptOutputFileName) {

      this(new MatsimNetworkWriterSettings(outputDirectory, networkOutputFileName, countryName),
          new MatsimZoningWriterSettings(outputDirectory, ptOutputFileName, countryName),
          new MatsimPtServicesWriterSettings(outputDirectory, ptOutputFileName, countryName));
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void logSettings(int level){
    LOGGER.info(LoggingUtils.settingsHeader("MATSim intermodal writer settings"));
    super.logSettings(level);
  }

  /** Collect zoning settings (if present)
   * @return zoning settings
   */
  @NestedSettingsKey(key = "zoning", level = SettingsKeyLevel.UNCOMMON,
      description = "The settings of the zoning writer: a settings file relative to this file, "
          + "its keys, or a list of both")
  public MatsimZoningWriterSettings getZoningSettings() {
    return zoningSettings;
  }

  /** Collect routedServicesWriterSettings
   * @return routedServicesWriterSettings
   */
  @NestedSettingsKey(key = "ptServices", level = SettingsKeyLevel.UNCOMMON,
      description = "The settings of the public transport services writer: a settings file relative to this file, "
          + "its keys, or a list of both")
  public MatsimPtServicesWriterSettings getPtServicesSettings() {
    return ptServicesSettings;
  }

  /** Collect network settings
   * @return network settings
   */
  @NestedSettingsKey(key = "network", level = SettingsKeyLevel.STANDARD,
      description = "The settings of the network writer: a settings file relative to this file, "
          + "its keys, or a list of both")
  public  MatsimNetworkWriterSettings getNetworkSettings() {
    return networkSettings;
  }


  /**
   * Set the decimal format of the network, zoning and services settings
   *
   * @param decimalFormat to use
   */
  @DelegatedToSyncedInternalSettingsKeys("decimalFormat")
  public void setDecimalFormat(DecimalFormat decimalFormat) {
    getNetworkSettings().setDecimalFormat(decimalFormat);
    getZoningSettings().setDecimalFormat(decimalFormat);
    getPtServicesSettings().setDecimalFormat(decimalFormat);
  }

  /**
   * Set whether the network, zoning and services files are written as GZip
   *
   * @param flag when true, written as GZip
   */
  @DelegatedToSyncedInternalSettingsKeys("writeAsGZip")
  public void setWriteAsGZip(boolean flag) {
    getNetworkSettings().setWriteAsGZip(flag);
    getZoningSettings().setWriteAsGZip(flag);
    getPtServicesSettings().setWriteAsGZip(flag);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public SettingsSchema getSettingsSchema() {
    return PlanitMatsimWriterSettingsSchema.SCHEMA;
  }
}
