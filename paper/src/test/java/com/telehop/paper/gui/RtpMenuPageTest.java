package com.telehop.paper.gui;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RtpMenuPageTest {
    @Test void smallRegionMenusMatchTheChestExamples() {
        assertEquals(List.of(12, 14), RtpGui.Page.forItems(2, 3, false, 0).regionSlots(4));
        assertEquals(List.of(11, 13, 15), RtpGui.Page.forItems(3, 3, false, 0).regionSlots(4));
        assertEquals(List.of(10, 12, 14, 16), RtpGui.Page.forItems(4, 3, false, 0).regionSlots(4));
        assertEquals(List.of(11, 12, 13, 14, 15), RtpGui.Page.forItems(5, 3, false, 0).regionSlots(4));
        assertEquals(List.of(10, 11, 12, 14, 15, 16), RtpGui.Page.forItems(6, 3, false, 0).regionSlots(4));
        assertEquals(List.of(10, 11, 12, 13, 14, 15, 16), RtpGui.Page.forItems(7, 3, false, 0).regionSlots(4));
        assertEquals(List.of(12, 13, 14), RtpGui.Page.forItems(3, 3, false, 0).regionSlots(0));
        assertEquals(List.of(9, 11, 13, 15, 17), RtpGui.Page.forItems(5, 3, false, 0).regionSlots(5));
    }

    @Test void regionsShareRowsEvenlyAndNeverCoverNavigation() {
        assertEquals(List.of(11, 12, 13, 14, 15, 20, 21, 22, 23, 24), RtpGui.Page.forItems(10, 3, false, 0).regionSlots(4));
        for (int count = 0; count <= 110; count++) {
            for (int page = 0; page <= RtpGui.Page.forItems(count, 3, false, 0).last(); page++) {
                var current = RtpGui.Page.forItems(count, 3, false, page);
                var slots = current.regionSlots(4);
                assertEquals(current.end() - current.start(), new HashSet<>(slots).size());
                assertTrue(IntStream.range(1, slots.size()).allMatch(i -> slots.get(i) > slots.get(i - 1)));
                assertTrue(slots.stream().allMatch(slot -> slot >= 0 && slot < 9 * (current.paged() ? 5 : current.rows())));
            }
        }
    }

    @Test void everyDestinationIsReachableWithNavigationSpace() {
        assertEquals(new RtpGui.Page(0, 54, 6, 0, 0), RtpGui.Page.forItems(54, 3, false, 0));
        assertEquals(new RtpGui.Page(45, 54, 6, 1, 1), RtpGui.Page.forItems(54, 3, true, 1));
        assertEquals(new RtpGui.Page(90, 101, 6, 2, 2), RtpGui.Page.forItems(101, 3, true, 999));
    }
}
