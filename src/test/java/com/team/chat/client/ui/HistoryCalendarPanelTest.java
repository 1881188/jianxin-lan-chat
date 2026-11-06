package com.team.chat.client.ui;
import java.awt.*;
import java.time.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class HistoryCalendarPanelTest {
    JButton day(Container root,String date){for(var child:root.getComponents()){if(child instanceof JButton button&&("day-"+date).equals(button.getName()))return button;if(child instanceof Container c){var result=day(c,date);if(result!=null)return result;}}return null;}
    @Test void leapMonthShowsActivityAndBothEmptyAndActiveDaysCanBeChosen()throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var chosen=new ArrayList<LocalDate>();var panel=new HistoryCalendarPanel(LocalDate.of(2024,2,1),LocalDate.of(2024,2,20),m->{},chosen::add);
            long[] counts=new long[29];counts[28]=12;panel.loaded(YearMonth.of(2024,2),counts);
            assertTrue(day(panel,"2024-02-29").getToolTipText().contains("12 条"));assertTrue(day(panel,"2024-02-28").getToolTipText().contains("暂无"));assertNull(day(panel,"2024-02-30"));
            day(panel,"2024-02-29").doClick();day(panel,"2024-02-28").doClick();assertEquals(List.of(LocalDate.of(2024,2,29),LocalDate.of(2024,2,28)),chosen);
        });
    }
    @Test void monthChangeClearsOldMarkersAndLateResponseDoesNotPaintWrongMonth()throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var requested=new ArrayList<YearMonth>();var panel=new HistoryCalendarPanel(LocalDate.of(2026,10,6),LocalDate.of(2026,11,6),requested::add,d->{});
            panel.showMonth(YearMonth.of(2026,11));panel.loaded(YearMonth.of(2026,10),new long[31]);assertTrue(day(panel,"2026-11-01").getToolTipText().contains("尚未加载"));
            assertEquals(List.of(YearMonth.of(2026,11)),requested);panel.loaded(YearMonth.of(2026,11),new long[30]);assertTrue(day(panel,"2026-11-01").getToolTipText().contains("暂无"));
            panel.failed("重试");assertTrue(day(panel,"2026-11-01").getToolTipText().contains("尚未加载"));panel.showMonth(YearMonth.of(1969,12));assertEquals(YearMonth.of(2026,11),panel.month());
        });
    }
}
