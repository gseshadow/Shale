package com.shale.contracts;

import com.shale.core.model.CalendarEventType;
import java.util.List;

public interface CalendarEventTypeRecords {
    List<CalendarEventType> listEffectiveEventTypes(int shaleClientId);
}
