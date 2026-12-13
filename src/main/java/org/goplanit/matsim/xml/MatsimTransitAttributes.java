package org.goplanit.matsim.xml;

/**
 * MATSIM transit XML attributes used
 * 
 * @author markr
 *
 */
public class MatsimTransitAttributes {

  /**
   * Default constructor
   */
  public MatsimTransitAttributes() {
  }

  /** class */
  public static final String CLASS = "class";
  
  /** x */
  public static final String X = "x";  

  /** y */
  public static final String Y = "y";
  
  /** z */
  public static final String Z = "z";

  /** linkRefId */
  public static final String LINK_REF_ID = "linkRefId";

  /** refId */
  public static final String REF_ID = "refId";

  /** isBlocking */
  public static final String IS_BLOCKING = "isBlocking";

  /** arrivalOffset */
  public static final String ARRIVAL_OFFSET = "arrivalOffset";
  /** departureOffset */
  public static final String DEPARTURE_OFFSET = "departureOffset";
  /** awaitDeparture */
  public static final String AWAIT_DEPARTURE = "awaitDeparture";

  /** departureTime */
  public static final String DEPARTURE_TIME = "departureTime";
}
