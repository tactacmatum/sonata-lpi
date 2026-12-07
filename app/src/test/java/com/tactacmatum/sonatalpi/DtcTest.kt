package com.tactacmatum.sonatalpi
import org.junit.Test
import org.junit.Assert.*
class DtcTest {
    @Test fun confirmedCodes(){assertEquals(setOf("P0300","P0171"),Dtc.parse("43 02 03 00 01 71\r>","03").codes)}
    @Test fun empty(){assertEquals(Dtc.Scan(true,emptySet()),Dtc.parse("43 00\r>","03"))}
    @Test fun invalid(){assertFalse(Dtc.parse("NO DATA\r>","03").valid);assertFalse(Dtc.parse("43 02 03 00","03").valid)}
    @Test fun pending(){assertEquals(setOf("P0301"),Dtc.parse("47 01 03 01","07").codes)}
    @Test fun permanent(){assertEquals(setOf("U0100"),Dtc.parse("4A 01 C1 00","0A").codes)}
    @Test fun multiline(){assertEquals(setOf("P0300","P0171","P0420"),Dtc.parse("008\r0:43 03 03 00 01 71\r1:04 20","03").codes)}
    @Test fun clear(){assertTrue(Dtc.clearAck("44\r>"));assertFalse(Dtc.clearAck("NO DATA\r>"))}
}
