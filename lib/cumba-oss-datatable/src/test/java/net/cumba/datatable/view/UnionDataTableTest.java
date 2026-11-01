package net.cumba.datatable.view;

// Contract-module copy of the implementation module's test of the same name
// (PLAN-datatable-api-for-engine-mq13 T2): the class under test moved into this module, whose
// Pitest sees only this module's tests.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.testsupport.StoredColumn;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link UnionDataTable}: offset arithmetic at member boundaries, first-seen column union
 * with the absent-column default for a member-absent cell, the constructor guards (type clash,
 * unknown row count, int ceiling, case-sensitivity mismatch), member-local {@code getRealRowIndex},
 * and the {@code UNION_OF} metadata.
 */
class UnionDataTableTest
{

    private static IDataTable table(String name, String[] colNames, DataValueType[] colTypes,
            Object[][] data)
    {
        return table(name, colNames, colTypes, data, false, null);
    }


    private static IDataTable table(String name, String[] colNames, DataValueType[] colTypes,
            Object[][] data, boolean caseSensitive, Object[] metaKv)
    {
        int colCount = colNames.length;
        int rowCount = data.length;
        StoredColumn[] columns = new StoredColumn[colCount];
        DataTableColumnMeta[] colMetas = new DataTableColumnMeta[colCount];
        for (int c = 0; c < colCount; c++)
        {
            columns[c] = new StoredColumn(c, colTypes[c]);
            colMetas[c] = DataTableColumnMeta.builder().index(c).name(colNames[c]).type(colTypes[c])
                    .build();
        }
        for (Object[] row : data)
        {
            for (int c = 0; c < colCount; c++)
            {
                columns[c].addElement(row[c]);
            }
        }
        for (StoredColumn col : columns)
        {
            col.complete();
        }
        DataTableMeta.DataTableMetaBuilder mb = DataTableMeta.builder().name(name)//
                .columns(colMetas).rowCount(rowCount).totalRowCount(rowCount)//
                .columnNameCaseSensitive(caseSensitive);
        if (metaKv != null)
        {
            mb.addMetaData((String) metaKv[0], metaKv[1]);
        }
        return new ColumnCachedDataTable(mb.build(), columns);
    }


    private static IDataTable lbch()
    {
        return table("lbch", new String[]
        {
                "USUBJID", "LBSEQ", "LBORRES", "LBSPEC"
        }, new DataValueType[]
        {
                DataValueType.STRING, DataValueType.LONG, DataValueType.STRING, DataValueType.STRING
        }, new Object[][]
        {
                {
                        "U1", 1L, "res-ch-1", "SERUM"
                },
                {
                        "U1", 2L, "res-ch-2", "SERUM"
                }
        });
    }


    private static IDataTable lbhe()
    {
        // No LBSPEC column: reads of LBSPEC on lbhe rows answer the absent-column default (""),
        // not an error.
        return table("lbhe", new String[]
        {
                "USUBJID", "LBSEQ", "LBORRES"
        }, new DataValueType[]
        {
                DataValueType.STRING, DataValueType.LONG, DataValueType.STRING
        }, new Object[][]
        {
                {
                        "U2", 9L, "res-he-9"
                }
        });
    }


    private static IDataTable lbur()
    {
        return table("lbur", new String[]
        {
                "USUBJID", "LBSEQ", "LBORRES", "LBMETHOD"
        }, new DataValueType[]
        {
                DataValueType.STRING, DataValueType.LONG, DataValueType.STRING, DataValueType.STRING
        }, new Object[][]
        {
                {
                        "U3", 4L, "res-ur-4", "DIPSTICK"
                },
                {
                        "U3", 5L, "res-ur-5", "DIPSTICK"
                }
        });
    }

    // ------------------------------------------------------------------ row/offset arithmetic


    @Test
    void twoMembers_rowsStackInMemberOrder()
    {
        UnionDataTable union = new UnionDataTable("LB", lbch(), lbhe());
        assertEquals(3, union.getRowCount());
        int lborres = union.getMetaData().getColumnIndex("LBORRES");
        assertEquals("res-ch-1", union.getDataValue(0, lborres).getValueAsString());
        assertEquals("res-ch-2", union.getDataValue(1, lborres).getValueAsString());
        assertEquals("res-he-9", union.getDataValue(2, lborres).getValueAsString());
    }


    @Test
    void threeMembers_boundaryRowsResolveToTheRightMember()
    {
        UnionDataTable union = new UnionDataTable("LB", lbch(), lbhe(), lbur());
        assertEquals(5, union.getRowCount());
        int usubjid = union.getMetaData().getColumnIndex("USUBJID");
        // First and last row of each member.
        assertEquals("U1", union.getDataValue(0, usubjid).getValueAsString());
        assertEquals("U1", union.getDataValue(1, usubjid).getValueAsString());
        assertEquals("U2", union.getDataValue(2, usubjid).getValueAsString());
        assertEquals("U3", union.getDataValue(3, usubjid).getValueAsString());
        assertEquals("U3", union.getDataValue(4, usubjid).getValueAsString());
    }


    @Test
    void memberOf_boundaries()
    {
        UnionDataTable union = new UnionDataTable("LB", lbch(), lbhe(), lbur());
        assertEquals(0, union.memberOf(0));
        assertEquals(0, union.memberOf(1));
        assertEquals(1, union.memberOf(2));
        assertEquals(2, union.memberOf(3));
        assertEquals(2, union.memberOf(4));
    }


    @Test
    void zeroRowMember_isSkippedByTheOffsetSearch()
    {
        IDataTable empty = table("lbxx", new String[]
        {
                "USUBJID", "LBSEQ", "LBORRES"
        }, new DataValueType[]
        {
                DataValueType.STRING, DataValueType.LONG, DataValueType.STRING
        }, new Object[][] {});
        UnionDataTable union = new UnionDataTable("LB", lbch(), empty, lbhe());
        assertEquals(3, union.getRowCount());
        assertEquals(0, union.memberOf(1));
        // Row 2 sits on the empty member's (zero-width) offset — it belongs to lbhe.
        assertEquals(2, union.memberOf(2));
        int lborres = union.getMetaData().getColumnIndex("LBORRES");
        assertEquals("res-he-9", union.getDataValue(2, lborres).getValueAsString());
    }


    @Test
    void singleMember_returnsItsOwnValues()
    {
        UnionDataTable union = new UnionDataTable("LB", lbch());
        assertEquals(2, union.getRowCount());
        int lborres = union.getMetaData().getColumnIndex("LBORRES");
        assertEquals("res-ch-2", union.getDataValue(1, lborres).getValueAsString());
        assertEquals(0, union.memberOf(1));
    }


    @Test
    void getRealRowIndex_isMemberLocal()
    {
        UnionDataTable union = new UnionDataTable("LB", lbch(), lbhe());
        assertEquals(0, union.getRealRowIndex(0));
        assertEquals(1, union.getRealRowIndex(1));
        // lbhe's only row is its row 0 — member-local, not union-local (see the class Javadoc).
        assertEquals(0, union.getRealRowIndex(2));
    }

    // ------------------------------------------------------------------------- column union


    @Test
    void columnUnion_isFirstSeenOrder()
    {
        UnionDataTable union = new UnionDataTable("LB", lbch(), lbhe(), lbur());
        DataTableMeta meta = union.getMetaData();
        assertEquals(5, meta.getColumnCount());
        assertEquals("USUBJID", meta.getColumn(0).getName());
        assertEquals("LBSEQ", meta.getColumn(1).getName());
        assertEquals("LBORRES", meta.getColumn(2).getName());
        assertEquals("LBSPEC", meta.getColumn(3).getName());
        assertEquals("LBMETHOD", meta.getColumn(4).getName());
    }


    @Test
    void charColumnMissingFromAMember_readsTheEmptyStringNeverNull()
    {
        UnionDataTable union = new UnionDataTable("LB", lbch(), lbhe());
        int lbspec = union.getMetaData().getColumnIndex("LBSPEC");
        // lbch rows carry the value.
        assertEquals("SERUM", union.getDataValue(0, lbspec).getValueAsString());
        // lbhe lacks the STRING LBSPEC: the absent-column default "", on both channels (owner
        // ruling SVY OQ8 ⓑ, D34 #3/#4) - a present value, not a missing one; never null (D46).
        IDataValue dv = union.getDataValue(2, lbspec);
        assertFalse(dv.isMissingOrInvalid());
        assertEquals("", dv.getValue());
        assertEquals("", union.getValue(2, lbspec));
    }


    /**
     * SVY OQ8 ⓑ, the numeric half: a member-absent cell of every non-STRING column keeps
     * {@link MissingValue#MIS} on both channels &mdash; the absent-column default of a numeric
     * column &mdash; and stays {@code isMissingOrInvalid()}.
     */
    @Test
    void nonCharColumnMissingFromAMember_staysMissing()
    {
        IDataTable withExtra = table("lbc2", new String[]
        {
                "USUBJID", "LBSEQ", "LBSTRESN", "LBFLAG"
        }, new DataValueType[]
        {
                DataValueType.STRING, DataValueType.LONG, DataValueType.DOUBLE,
                DataValueType.BOOLEAN
        }, new Object[][]
        {
                {
                        "U4", 3L, 12.5, true
                }
        });

        UnionDataTable union = new UnionDataTable("LB", lbhe(), withExtra);
        for (String name : new String[]
        {
                "LBSTRESN", "LBFLAG"
        })
        {
            int c = union.getMetaData().getColumnIndex(name);
            assertEquals(MissingValue.MIS, union.getValue(0, c), name);
            assertEquals(MissingValue.MIS, union.getDataValue(0, c).getValue(), name);
            assertTrue(union.getDataValue(0, c).isMissingOrInvalid(), name);
        }
    }


    @Test
    void typeClash_failsTheUnion_namingColumnAndMembers()
    {
        IDataTable numeric = table("lbch", new String[]
        {
                "USUBJID", "LBSTRESN"
        }, new DataValueType[]
        {
                DataValueType.STRING, DataValueType.LONG
        }, new Object[][]
        {
                {
                        "U1", 1L
                }
        });
        IDataTable text = table("lbhe", new String[]
        {
                "USUBJID", "LBSTRESN"
        }, new DataValueType[]
        {
                DataValueType.STRING, DataValueType.STRING
        }, new Object[][]
        {
                {
                        "U2", "high"
                }
        });
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new UnionDataTable("LB", numeric, text));
        assertTrue(ex.getMessage().contains("LBSTRESN"), ex.getMessage());
        assertTrue(ex.getMessage().contains("lbch"), ex.getMessage());
        assertTrue(ex.getMessage().contains("lbhe"), ex.getMessage());
        assertTrue(ex.getMessage().contains("LONG"), ex.getMessage());
        assertTrue(ex.getMessage().contains("STRING"), ex.getMessage());
    }

    // ------------------------------------------------------------------------------- guards


    @Test
    void outOfRangeRowAndColumn_throw()
    {
        UnionDataTable union = new UnionDataTable("LB", lbch(), lbhe());
        assertThrows(IndexOutOfBoundsException.class, () -> union.getDataValue(3, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> union.getDataValue(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> union.getDataValue(0, 99));
        assertThrows(IndexOutOfBoundsException.class, () -> union.getValue(0, -1));
        assertThrows(IndexOutOfBoundsException.class, () -> union.memberOf(3));
        assertThrows(IndexOutOfBoundsException.class, () -> union.getRealRowIndex(-1));
    }


    @Test
    void emptyOrNullMemberArray_rejected()
    {
        assertThrows(IllegalArgumentException.class, () -> new UnionDataTable("LB"));
        assertThrows(IllegalArgumentException.class,
                () -> new UnionDataTable("LB", (IDataTable[]) null));
        assertThrows(IllegalArgumentException.class, () -> new UnionDataTable("LB", lbch(), null));
    }


    @Test
    void unknownRowCountMember_rejected()
    {
        IDataTable unknown = new RowCountOverride(lbch(), -1);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new UnionDataTable("LB", unknown, lbhe()));
        assertTrue(ex.getMessage().contains("unknown row count"), ex.getMessage());
    }


    @Test
    void rowCountSumPastIntRange_rejected()
    {
        IDataTable big1 = new RowCountOverride(lbch(), Integer.MAX_VALUE);
        IDataTable big2 = new RowCountOverride(lbhe(), Integer.MAX_VALUE);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new UnionDataTable("LB", big1, big2));
        assertTrue(ex.getMessage().contains("int range"), ex.getMessage());
    }


    @Test
    void caseSensitivityMismatch_rejected()
    {
        IDataTable sensitive = table("lbhe", new String[]
        {
                "USUBJID"
        }, new DataValueType[]
        {
                DataValueType.STRING
        }, new Object[][]
        {
                {
                        "U2"
                }
        }, true, null);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new UnionDataTable("LB", lbch(), sensitive));
        assertTrue(ex.getMessage().contains("case-sensitivity"), ex.getMessage());
    }

    // ------------------------------------------------------------------------------ metadata


    @Test
    void metaData_namesTheDomainAndListsTheMembers_withoutInheritingMemberMeta()
    {
        IDataTable first = table("lbch", new String[]
        {
                "USUBJID"
        }, new DataValueType[]
        {
                DataValueType.STRING
        }, new Object[][]
        {
                {
                        "U1"
                }
        }, false, new Object[]
        {
                UnionDataTable.META_UNION_OF, "inherited-should-not-win"
        });
        UnionDataTable union = new UnionDataTable("LB", first, lbhe());
        DataTableMeta meta = union.getMetaData();
        assertEquals("LB", meta.getName());
        assertEquals("lbch,lbhe", meta.getMetaData(UnionDataTable.META_UNION_OF));
        assertNull(meta.getTableURI());
    }

    /** Delegates everything to a backing table but reports a fixed row count. */
    private static final class RowCountOverride implements IDataTable
    {

        private final IDataTable backing;

        private final long rowCount;

        RowCountOverride(IDataTable backing, long rowCount)
        {
            this.backing = backing;
            this.rowCount = rowCount;
        }


        @Override
        public DataTableMeta getMetaData()
        {
            return backing.getMetaData();
        }


        @Override
        public long getRowCount()
        {
            return rowCount;
        }


        @Override
        public Object getValue(long aRow, int aColumn)
        {
            return backing.getValue(aRow, aColumn);
        }

    }

}
