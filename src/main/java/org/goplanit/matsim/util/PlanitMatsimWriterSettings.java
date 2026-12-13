package org.goplanit.matsim.util;

import org.goplanit.converter.ConverterWriterSettings;
import org.goplanit.converter.FileBasedConverterWriterSettings;
import org.goplanit.converter.SingleFileBasedConverterWriterSettings;
import org.goplanit.utils.math.Precision;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.goplanit.utils.misc.LoggingUtils;
import org.goplanit.utils.settings.SettingsSchema;
import org.goplanit.utils.settings.YamlWriteSettingsSupport;
import org.goplanit.utils.settings.annotations.SettingsHeader;
import org.goplanit.utils.settings.annotations.SettingsKeyLevel;
import org.goplanit.utils.settings.annotations.SettingsRead;
import org.goplanit.utils.settings.annotations.SettingsWrite;

import java.nio.file.Path;
import java.text.DecimalFormat;
import java.util.logging.Logger;

/**
 * Base writer settings class to be used by all available matsim writer settings classes.
 * Contains the output directory and destination country name used
 * <p>
 * Each MATSim writer has a settings file of its own, headed {@code planitMatsimWriterSettings: 1}, holding the keys
 * every MATSim writer shares at the top level, those declared here, and its own keys in the section of its type, such
 * as
 * </p>
 * <pre>
 * planitMatsimWriterSettings: 1
 * outputDirectory: out
 * country: Australia
 * writeAsGZip: false
 * network:
 *   fileName: roads
 * </pre>
 * <p>
 * One header serves every MATSim writer, so a file of the keys every writer shares can be stacked under each writer's
 * own file. Each writer's settings class makes its settings from such files, such as
 * {@code MatsimNetworkWriterSettings.createFromYaml(sources)}, laid out as {@link PlanitMatsimWriterSettingsSchema}
 * says.
 * </p>
 *
 * @author markr
 *
 */
@SettingsHeader(key = "planitMatsimWriterSettings", version = 1)
public abstract class PlanitMatsimWriterSettings extends SingleFileBasedConverterWriterSettings
    implements ConverterWriterSettings, YamlWriteSettingsSupport {

  private static final Logger LOGGER = Logger.getLogger(PlanitMatsimWriterSettings.class.getCanonicalName());

  /**
   * number of decimals to use, default is Precision.DEFAULT_DECIMAL_FORMAT
   */
  protected DecimalFormat decimalFormat = Precision.DEFAULT_DECIMAL_FORMAT;

  /**
   * Choice on how to write MATSim XML files, as GZipped or not
   */
  protected boolean writeAsGZip = DEFAULT_WRITE_GZIP;

  /**
   * default names used for MATSIM public transport schedule file
   */
  public static final String DEFAULT_TRANSIT_SCHEDULE_FILE_NAME = "output_transitschedule";

  /**
   * default names used for MATSIM network file
   */
  public static final String DEFAULT_NETWORK_FILE_NAME = "output_network";

  /**
   * default names used for MATSIM plans file
   */
  public static final String DEFAULT_PLANS_FILE_NAME = "output_plans";

  /**
   * Default is to write XML files as gzipped
   */
  public static final boolean DEFAULT_WRITE_GZIP = true;

  /**
   * Default constructor 
   */
  public PlanitMatsimWriterSettings() {
    super();
  }
  
  /**
   * Constructor
   * 
   * @param outputDirectory to use
   * @param outputFileName to use
   * @param countryName to use
   */
  public PlanitMatsimWriterSettings(
      final String outputDirectory, final String outputFileName, final String countryName) {
    super(outputDirectory, outputFileName, countryName);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void logSettings(int level) {
    super.logSettings(level);
    LOGGER.info(LoggingUtils.settingsValue("Decimal fidelity", decimalFormat.getMaximumFractionDigits(), level));
    LOGGER.info(LoggingUtils.settingsValue("Write as GZip", isWriteAsGZip(), level));
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public void reset() {
    super.reset();
    this.decimalFormat = Precision.DEFAULT_DECIMAL_FORMAT;
    this.writeAsGZip = DEFAULT_WRITE_GZIP;
  }

  /** Collect number of decimals used in writing coordinates
   *
   * @return number of decimals used
   */
  @SettingsRead(key = "decimalFormat")
  public DecimalFormat getDecimalFormat() {
    return decimalFormat;
  }

  /** Set number of decimals used in writing coordinates
   *
   * @param decimalFormat format to use
   */
  @SettingsWrite(key = "decimalFormat", level = SettingsKeyLevel.UNCOMMON,
      description = "The pattern numbers are written with, such as #.###, as Java's DecimalFormat reads it")
  public void setDecimalFormat(DecimalFormat decimalFormat) {
    this.decimalFormat = decimalFormat;
  }

  /**
   * Write XML as gzipped xml
   * @param flag flag
   */
  @SettingsWrite(key = "writeAsGZip", level = SettingsKeyLevel.STANDARD,
      description = "Write the MATSim files gzipped, adding .gz to their names")
  public void setWriteAsGZip(boolean flag) {
    this.writeAsGZip = flag;
  }

  /**
   * Write XML as gzipped xml
   * @return flag
   */
  @SettingsRead(key = "writeAsGZip")
  public boolean isWriteAsGZip() {
    return writeAsGZip;
  }

  /**
   * Set the folder to write to, declared here so it sits at the top level of every writer's settings file
   *
   * @param outputDirectory to use
   */
  @Override
  @SettingsWrite(key = "outputDirectory", level = SettingsKeyLevel.STANDARD,
      description = FileBasedConverterWriterSettings.OUTPUT_DIRECTORY_DESCRIPTION)
  public void setOutputDirectory(Path outputDirectory) {
    super.setOutputDirectory(outputDirectory);
  }

  /**
   * Set the country written for, declared here so it sits at the top level of every writer's settings file
   *
   * @param countryName to use
   */
  @Override
  @SettingsWrite(key = "country", level = SettingsKeyLevel.STANDARD,
      description = FileBasedConverterWriterSettings.COUNTRY_DESCRIPTION)
  public void setCountry(String countryName) {
    super.setCountry(countryName);
  }

  /**
   * Set the coordinate reference system to write in, declared here so it sits at the top level of every writer's
   * settings file
   *
   * @param destinationCoordinateReferenceSystem to use
   */
  @Override
  @SettingsWrite(key = "destinationCrs", level = SettingsKeyLevel.STANDARD,
      description = FileBasedConverterWriterSettings.DESTINATION_CRS_DESCRIPTION)
  public void setDestinationCoordinateReferenceSystem(CoordinateReferenceSystem destinationCoordinateReferenceSystem) {
    super.setDestinationCoordinateReferenceSystem(destinationCoordinateReferenceSystem);
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public SettingsSchema getSettingsSchema() {
    return PlanitMatsimWriterSettingsSchema.SCHEMA;
  }
}
