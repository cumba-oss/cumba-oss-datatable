package net.cumba.cdisc.metadata.store;

/**
 * What a codetable's paired codelist stands for, relative to the test it is paired with
 * (PLAN-corej-engine-sdtm-increment-gaps ENG-D15). Decided by a closed roster keyed on the paired
 * codelist's submission value at seed time, never by the column header's wording.
 */
public enum CodetableRole
{
    /** The codelist holds the test's result values ({@code --ORRES} / {@code --STRESC}). */
    RESULT,

    /** The codelist holds the test's result units ({@code --ORRESU} / {@code --STRESU}). */
    UNIT,

    /**
     * The codelist pairs the test with some other variable (a test detail, a method, a position,
     * …), or is off the role roster. Kept in the store and never answered: a pairing whose role is
     * not known must not be read as a result (that would make a test fire on every value).
     */
    UNCLASSIFIED
}
