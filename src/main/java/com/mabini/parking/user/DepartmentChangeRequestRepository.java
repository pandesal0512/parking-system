package com.mabini.parking.user;

import com.mabini.parking.common.enums.DepartmentRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DepartmentChangeRequestRepository extends JpaRepository<DepartmentChangeRequest, Long> {

    boolean existsByUserIdAndStatus(Long userId, DepartmentRequestStatus status);

    List<DepartmentChangeRequest> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<DepartmentChangeRequest> findByStatusOrderByCreatedAtAsc(DepartmentRequestStatus status);
}
