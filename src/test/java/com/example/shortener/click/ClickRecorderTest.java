package com.example.shortener.click;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;

class ClickRecorderTest {

	private final List<List<ClickEvent>> saved = new CopyOnWriteArrayList<>();
	private final ClickRepository repository = mock(ClickRepository.class);
	private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

	private void saveSuccessfullyAfter(int failures) {
		AtomicInteger calls = new AtomicInteger();
		doAnswer(call -> {
			if (calls.getAndIncrement() < failures) {
				throw new QueryTimeoutException("database is slow");
			}
			saved.add(call.getArgument(0));
			return null;
		}).when(repository).insertAll(any());
	}

	private ClickRecorder recorder(int capacity) {
		return new ClickRecorder(repository, metrics, capacity);
	}

	private static void record(ClickRecorder recorder, int clicks) {
		for (int i = 0; i < clicks; i++) {
			recorder.record(new ClickEvent(i, Instant.EPOCH, null, null, null));
		}
	}

	private int savedClicks() {
		return saved.stream().mapToInt(List::size).sum();
	}

	@Test
	void stopSavesEverythingStillQueuedInBatches() {
		saveSuccessfullyAfter(0);
		ClickRecorder recorder = recorder(2000);
		record(recorder, 1200);
		recorder.start();
		recorder.stop();
		assertThat(saved).extracting(List::size).containsExactly(500, 500, 200);
	}

	@Test
	void fullQueueDropsAndCountsInsteadOfBlocking() {
		saveSuccessfullyAfter(0);
		ClickRecorder recorder = recorder(10); // worker not started, so nothing drains the queue
		record(recorder, 15);
		assertThat(metrics.counter("clicks.dropped").count()).isEqualTo(5);
	}

	@Test
	void failedBatchIsRetried() {
		saveSuccessfullyAfter(2);
		ClickRecorder recorder = recorder(10);
		record(recorder, 3);
		recorder.start();
		recorder.stop();
		assertThat(savedClicks()).isEqualTo(3);
		assertThat(metrics.counter("clicks.dropped").count()).isZero();
	}

	@Test
	void batchThatKeepsFailingIsCountedAsDropped() {
		saveSuccessfullyAfter(3);
		ClickRecorder recorder = recorder(10);
		record(recorder, 3);
		recorder.start();
		recorder.stop();
		assertThat(savedClicks()).isZero();
		assertThat(metrics.counter("clicks.dropped").count()).isEqualTo(3);
	}

	@Test
	void canBeStartedAgainAfterStopping() {
		saveSuccessfullyAfter(0);
		ClickRecorder recorder = recorder(10);
		recorder.start();
		recorder.stop();
		record(recorder, 1);
		recorder.start();
		recorder.stop();
		assertThat(savedClicks()).isEqualTo(1);
	}
}
