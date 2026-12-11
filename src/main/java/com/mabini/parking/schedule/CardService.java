package com.mabini.parking.schedule;

import com.mabini.parking.audit.AuditService;
import com.mabini.parking.common.enums.CardStatus;
import com.mabini.parking.common.enums.ReservationSource;
import com.mabini.parking.common.enums.ReservationStatus;
import com.mabini.parking.common.enums.UserType;
import com.mabini.parking.common.exception.ApiException;
import com.mabini.parking.settings.RuntimeSettings;
import com.mabini.parking.reservation.Reservation;
import com.mabini.parking.reservation.ReservationRepository;
import com.mabini.parking.schedule.dto.CardResponse;
import com.mabini.parking.schedule.dto.MeetingView;
import com.mabini.parking.user.User;
import com.mabini.parking.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Registration cards: a student uploads the PDF from the student portal, the system reads the class schedule from it,
 * and the super admin approves or rejects the card. Only an approved card's schedule can be used to reserve parking.
 */
@Service
public class CardService {

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private final RegistrationCardRepository cards;
    private final ClassScheduleEntryRepository entries;
    private final ReservationRepository reservations;
    private final UserRepository users;
    private final RuntimeSettings props;
    private final AuditService audit;
    private final Clock clock;

    public CardService(RegistrationCardRepository cards, ClassScheduleEntryRepository entries,
                       ReservationRepository reservations, UserRepository users, RuntimeSettings props, Clock clock, AuditService audit) {
        this.audit = audit;
        this.cards = cards;
        this.entries = entries;
        this.reservations = reservations;
        this.users = users;
        this.props = props;
        this.clock = clock;
    }

    /* ------------------------- the student ------------------------- */

    /** Saves the PDF, reads the schedule from it and sends the card to the super admin. A new upload replaces the old card. */
    @Transactional
    public CardResponse upload(Long userId, MultipartFile file) {
        User user = users.findById(userId)
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHORIZED", "Authentication is required."));
        if (user.getUserType() != UserType.STUDENT) {
            throw ApiException.forbidden("CARD_NOT_REQUIRED", "Only students upload a registration card.");
        }

        byte[] bytes = readPdf(file);
        ParsedCard parsed = readCard(bytes);

        RegistrationCard card = cards.findByUserId(userId).orElse(null);
        boolean replacing = card != null;
        String oldFile = replacing ? card.getFileName() : null;
        if (!replacing) {
            card = new RegistrationCard();
            card.setUser(user);
            card.setAutoReserve(props.autoReserveDefault());
        }

        String newFile = UUID.randomUUID() + ".pdf";
        store(newFile, bytes);
        try {
            card.setFileName(newFile);
            card.setOriginalName(cut(cleanFileName(file.getOriginalFilename()), 255));
            card.setStudentNumber(cut(parsed.studentNumber(), 40));
            card.setStudentName(cut(parsed.studentName(), 150));
            card.setCourse(cut(parsed.course(), 150));
            card.setYearLevel(cut(parsed.yearLevel(), 40));
            card.setBlockName(cut(parsed.block(), 40));
            card.setSchoolYearTerm(cut(parsed.schoolYearTerm(), 40));
            card.setPortalUrl(cut(parsed.portalUrl(), 500));
            card.setStatus(CardStatus.PENDING);
            card.setUploadedAt(LocalDateTime.now(clock));
            card.setReviewedBy(null);
            card.setReviewedAt(null);
            card.setReviewNote(null);
            card = cards.saveAndFlush(card);

            if (replacing) {
                entries.deleteByCardId(card.getId());
            }
            RegistrationCard saved = card;
            entries.saveAll(parsed.meetings().stream().map(m -> ClassScheduleEntry.from(saved, m)).toList());
        } catch (RuntimeException e) {
            deleteQuietly(newFile);
            throw e;
        }
        if (oldFile != null) {
            deleteQuietly(oldFile);
        }
        return toResponse(card, user);
    }

    @Transactional(readOnly = true)
    public CardResponse mine(Long userId) {
        RegistrationCard card = cards.findByUserId(userId)
                .orElseThrow(() -> ApiException.notFound("NO_CARD", "You have not uploaded a registration card yet."));
        return toResponse(card, card.getUser());
    }

    /** Turns automatic booking of the class days on or off. The choice is kept even before the card is approved. */
    @Transactional
    public CardResponse setAutoReserve(Long userId, boolean enabled) {
        RegistrationCard card = cards.findByUserId(userId)
                .orElseThrow(() -> ApiException.notFound("NO_CARD", "Upload your registration card first."));
        card.setAutoReserve(enabled);
        return toResponse(card, card.getUser());
    }

    /** The owner of a card (so the booking can run after the approval has been saved). */
    @Transactional(readOnly = true)
    public Long ownerId(Long cardId) {
        return find(cardId).getUser().getId();
    }

    /* ------------------------- the super admin ------------------------- */

    @Transactional(readOnly = true)
    public List<CardResponse> list(CardStatus status) {
        List<RegistrationCard> found = (status == null) ? cards.findAllWithUser() : cards.findByStatusWithUser(status);
        return found.stream().map(c -> toResponse(c, c.getUser())).toList();
    }

    @Transactional
    public CardResponse approve(Long cardId, Long staffId) {
        RegistrationCard card = find(cardId);
        if (card.getStatus() == CardStatus.APPROVED) {
            throw ApiException.conflict("INVALID_STATUS", "This card is already approved.");
        }
        review(card, CardStatus.APPROVED, staffId, null);
        audit.record("CARD_APPROVED", "CARD", cardId, card.getUser().getUsername());
        return toResponse(card, card.getUser());
    }

    /** Rejecting an approved card also cancels the future reservations that were made from its schedule. */
    @Transactional
    public CardResponse reject(Long cardId, Long staffId, String note) {
        RegistrationCard card = find(cardId);
        if (card.getStatus() == CardStatus.REJECTED) {
            throw ApiException.conflict("INVALID_STATUS", "This card is already rejected.");
        }
        boolean wasApproved = card.getStatus() == CardStatus.APPROVED;
        review(card, CardStatus.REJECTED, staffId, note == null || note.isBlank() ? null : note.trim());
        audit.record("CARD_REJECTED", "CARD", cardId, card.getUser().getUsername());

        if (wasApproved) {
            LocalDateTime now = LocalDateTime.now(clock);
            for (Reservation r : reservations.findByUserIdAndStatusIn(card.getUser().getId(), ReservationStatus.OPEN)) {
                if (r.getSource() == ReservationSource.SCHEDULE && r.getStartTime().isAfter(now)) {
                    r.setStatus(ReservationStatus.CANCELLED);
                    r.setCancelledAt(now);
                    r.setReviewNote("Your registration card was rejected.");
                }
            }
        }
        return toResponse(card, card.getUser());
    }

    /** The uploaded PDF, for the super admin to check against what was read from it. */
    @Transactional(readOnly = true)
    public StoredCard file(Long cardId) {
        RegistrationCard card = find(cardId);
        Path dir = directory();
        Path path = dir.resolve(card.getFileName()).normalize();
        if (!path.startsWith(dir)) {
            throw ApiException.notFound("FILE_NOT_FOUND", "The file for this card is missing.");
        }
        try {
            return new StoredCard(Files.readAllBytes(path), card.getUser().getUsername());
        } catch (IOException e) {
            throw ApiException.notFound("FILE_NOT_FOUND", "The file for this card is missing.");
        }
    }

    public record StoredCard(byte[] bytes, String ownerUsername) {
    }

    /* ------------------------- helpers ------------------------- */

    private RegistrationCard find(Long id) {
        return cards.findById(id).orElseThrow(() -> ApiException.notFound("CARD_NOT_FOUND", "Card not found."));
    }

    private void review(RegistrationCard card, CardStatus status, Long staffId, String note) {
        card.setStatus(status);
        card.setReviewedBy(users.getReferenceById(staffId));
        card.setReviewedAt(LocalDateTime.now(clock));
        card.setReviewNote(note);
    }

    private byte[] readPdf(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("NO_FILE", "Choose your registration card (a PDF file).");
        }
        if (file.getSize() > props.cards().maxBytes()) {
            throw ApiException.badRequest("FILE_TOO_LARGE", "That file is too large. The limit is "
                    + props.cards().maxBytes() / (1024 * 1024) + " MB.");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw ApiException.badRequest("UNREADABLE_PDF", "The file could not be read. Try uploading it again.");
        }
        // Do not trust the file name or the content type the browser sends: check the file itself.
        if (bytes.length < PDF_MAGIC.length) {
            throw ApiException.badRequest("NOT_A_PDF", "The registration card must be a PDF file.");
        }
        for (int i = 0; i < PDF_MAGIC.length; i++) {
            if (bytes[i] != PDF_MAGIC[i]) {
                throw ApiException.badRequest("NOT_A_PDF", "The registration card must be a PDF file.");
            }
        }
        return bytes;
    }

    /** Reads the card. The two text readings are tried in turn, and the first one that finds a schedule wins. */
    private ParsedCard readCard(byte[] pdf) {
        List<String> texts;
        try {
            texts = PdfText.extract(pdf);
        } catch (IOException e) {
            throw ApiException.badRequest("UNREADABLE_PDF",
                    "The PDF could not be read. Print the registration card from the student portal as a PDF and upload that.");
        }
        boolean looksRight = false;
        for (String text : texts) {
            if (!RegistrationCardParser.looksLikeRegistrationCard(text)) {
                continue;
            }
            looksRight = true;
            ParsedCard parsed = RegistrationCardParser.parse(text);
            if (!parsed.meetings().isEmpty()) {
                return parsed;
            }
        }
        if (!looksRight) {
            throw ApiException.badRequest("NOT_A_REGISTRATION_CARD",
                    "This does not look like a registration card from the student portal. Upload the PDF printed from the portal.");
        }
        throw ApiException.badRequest("NO_SCHEDULE_FOUND",
                "No class schedule was found on this card. Make sure it is the card with your subjects and meeting times.");
    }

    private Path directory() {
        return Path.of(props.cards().dir()).toAbsolutePath().normalize();
    }

    private void store(String fileName, byte[] bytes) {
        try {
            Path dir = directory();
            Files.createDirectories(dir);
            Files.write(dir.resolve(fileName), bytes);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_FAILED",
                    "The card could not be saved. Tell the parking office.");
        }
    }

    /** Cleanup: deletes cards that were rejected before the cutoff, with their schedule and the PDF file. Returns how many. */
    @Transactional
    public int purgeRejectedBefore(LocalDateTime cutoff) {
        List<RegistrationCard> old = cards.findReviewedBefore(CardStatus.REJECTED, cutoff);
        for (RegistrationCard card : old) {
            entries.deleteByCardId(card.getId());
            cards.delete(card);
            deleteQuietly(card.getFileName());
        }
        return old.size();
    }

    @Transactional(readOnly = true)
    public long countRejectedBefore(LocalDateTime cutoff) {
        return cards.countReviewedBefore(CardStatus.REJECTED, cutoff);
    }

    private void deleteQuietly(String fileName) {
        try {
            Files.deleteIfExists(directory().resolve(fileName));
        } catch (IOException | RuntimeException e) {
            // A leftover file is harmless; never fail the request because of it.
        }
    }

    private CardResponse toResponse(RegistrationCard c, User owner) {
        List<MeetingView> meetings = entries.findByCardId(c.getId()).stream()
                .map(ClassScheduleEntry::toMeeting)
                .sorted(Comparator.comparing(ClassMeeting::day).thenComparing(ClassMeeting::start))
                .map(MeetingView::from)
                .toList();
        return new CardResponse(c.getId(), c.getStatus(), c.getUploadedAt(), c.getReviewedAt(), c.getReviewNote(),
                owner.getFullName(), owner.getUsername(), owner.getSchoolId(),
                c.getStudentNumber(), c.getStudentName(), c.getCourse(), c.getYearLevel(), c.getBlockName(),
                c.getSchoolYearTerm(), c.getPortalUrl(), sameNumber(owner.getSchoolId(), c.getStudentNumber()),
                c.isAutoReserve(), meetings);
    }

    private static Boolean sameNumber(String schoolId, String cardNumber) {
        if (schoolId == null || schoolId.isBlank() || cardNumber == null || cardNumber.isBlank()) {
            return null;
        }
        return normalize(schoolId).equals(normalize(cardNumber));
    }

    private static String normalize(String value) {
        return value.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    private static String cleanFileName(String name) {
        return name == null ? null : name.replaceAll("[\\r\\n\\\\/]", "_");
    }

    private static String cut(String value, int max) {
        return (value == null || value.length() <= max) ? value : value.substring(0, max);
    }
}
