package com.mabini.parking.schedule;

import com.mabini.parking.common.enums.CardStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Finds a student's class schedule. Only a card the super admin approved counts. */
@Component
public class ScheduleLookup {

    private final RegistrationCardRepository cards;
    private final ClassScheduleEntryRepository entries;

    public ScheduleLookup(RegistrationCardRepository cards, ClassScheduleEntryRepository entries) {
        this.cards = cards;
        this.entries = entries;
    }

    /** The class meetings from the user's approved card, or an empty list when there is no approved card. */
    @Transactional(readOnly = true)
    public List<ClassMeeting> approvedMeetings(Long userId) {
        return cards.findByUserId(userId)
                .filter(c -> c.getStatus() == CardStatus.APPROVED)
                .map(c -> entries.findByCardId(c.getId()).stream().map(ClassScheduleEntry::toMeeting).toList())
                .orElse(List.of());
    }
}
