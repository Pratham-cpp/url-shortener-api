package com.example.shortener.link;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface LinkRepository extends JpaRepository<Link, Long> {

	Optional<Link> findByShortCode(String shortCode);

	boolean existsByShortCode(String shortCode);

	/** Always look links up together with their owner, so nobody can reach another user's link. */
	Optional<Link> findByIdAndUserId(long id, long userId);

	Page<Link> findByUserIdOrderByIdDesc(long userId, Pageable page);

	@Query(value = "SELECT nextval('short_code_seq')", nativeQuery = true)
	long nextCodeNumber();
}
