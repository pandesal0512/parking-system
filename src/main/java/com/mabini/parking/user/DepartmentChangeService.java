package com.mabini.parking.user;

import com.mabini.parking.audit.AuditService;
import com.mabini.parking.common.enums.Department;
import com.mabini.parking.common.enums.DepartmentRequestStatus;
import com.mabini.parking.common.enums.UserType;
import com.mabini.parking.common.exception.ApiException;
import com.mabini.parking.user.dto.DepartmentChangeResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Course and department changes. A student or faculty member asks; only the super admin decides.
 * The user's department changes when a request is approved, not when it is asked for.
 */
@Service
public class DepartmentChangeService {

    private final DepartmentChangeRequestRepository requests;
    private final UserRepository users;
    private final Clock clock;
    private final AuditService audit;

    public DepartmentChangeService(DepartmentChangeRequestRepository requests, UserRepository users, Clock clock, AuditService audit) {
        this.audit = audit;
        this.requests = requests;
        this.users = users;
        this.clock = clock;
    }

    @Transactional
    public DepartmentChangeResponse request(Long userId, Department department) {
        User user = users.findById(userId)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "Account not found."));
        requireStudentOrFaculty(user);
        if (department == user.getDepartment()) {
            throw ApiException.badRequest("SAME_DEPARTMENT", "That is already your course or department.");
        }
        if (requests.existsByUserIdAndStatus(userId, DepartmentRequestStatus.PENDING)) {
            throw ApiException.conflict("ALREADY_PENDING", "You already have a change waiting for approval.");
        }
        DepartmentChangeRequest request = new DepartmentChangeRequest();
        request.setUser(user);
        request.setRequestedDepartment(department);
        request.setStatus(DepartmentRequestStatus.PENDING);
        request.setCreatedAt(LocalDateTime.now(clock));
        return DepartmentChangeResponse.from(requests.save(request));
    }

    @Transactional(readOnly = true)
    public List<DepartmentChangeResponse> mine(Long userId) {
        return requests.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(DepartmentChangeResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<DepartmentChangeResponse> pending() {
        return requests.findByStatusOrderByCreatedAtAsc(DepartmentRequestStatus.PENDING).stream()
                .map(DepartmentChangeResponse::from).toList();
    }

    @Transactional
    public DepartmentChangeResponse approve(Long requestId, Long reviewerId) {
        DepartmentChangeRequest request = findPending(requestId);
        User user = request.getUser();
        user.setDepartment(request.getRequestedDepartment());
        users.save(user);
        decide(request, DepartmentRequestStatus.APPROVED, reviewerId, null);
        audit.record("DEPARTMENT_APPROVED", "DEPARTMENT_REQUEST", request.getId(), request.getUser().getUsername());
        return DepartmentChangeResponse.from(request);
    }

    @Transactional
    public DepartmentChangeResponse reject(Long requestId, Long reviewerId, String note) {
        DepartmentChangeRequest request = findPending(requestId);
        decide(request, DepartmentRequestStatus.REJECTED, reviewerId, note == null || note.isBlank() ? null : note.trim());
        audit.record("DEPARTMENT_REJECTED", "DEPARTMENT_REQUEST", request.getId(), request.getUser().getUsername());
        return DepartmentChangeResponse.from(request);
    }

    private void decide(DepartmentChangeRequest request, DepartmentRequestStatus status, Long reviewerId, String note) {
        User reviewer = users.findById(reviewerId)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "Account not found."));
        request.setStatus(status);
        request.setReviewedBy(reviewer);
        request.setReviewedAt(LocalDateTime.now(clock));
        request.setReviewNote(note);
        requests.save(request);
    }

    private DepartmentChangeRequest findPending(Long requestId) {
        DepartmentChangeRequest request = requests.findById(requestId)
                .orElseThrow(() -> ApiException.notFound("REQUEST_NOT_FOUND", "That request does not exist."));
        if (request.getStatus() != DepartmentRequestStatus.PENDING) {
            throw ApiException.conflict("NOT_PENDING", "This request was already decided.");
        }
        return request;
    }

    private void requireStudentOrFaculty(User user) {
        UserType type = user.getUserType();
        if (type != UserType.STUDENT && type != UserType.FACULTY) {
            throw ApiException.badRequest("NO_DEPARTMENT", "Only students and faculty have a course or department.");
        }
    }
}
