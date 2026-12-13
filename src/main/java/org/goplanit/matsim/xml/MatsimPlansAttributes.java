package org.goplanit.matsim.xml;

/**
 * MATSIM plan XML attributes used
 * 
 * @author markr
 *
 */
public class MatsimPlansAttributes {

  /**
   * Default constructor
   */
  public MatsimPlansAttributes() {
  }
  
  /** selected */
  public static final String SELECTED = "selected";
  /** end_time */
  public static final String END_TIME = "end_time";

  /** mode */
  public static final String MODE = "mode";

  /** name of the person attribute MATSim uses to find the replanning strategies and scoring parameters of a person */
  public static final String SUBPOPULATION = "subpopulation";
}
