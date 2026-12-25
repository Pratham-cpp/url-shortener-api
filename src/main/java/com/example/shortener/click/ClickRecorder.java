package com.example.shortener.click;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

/**
 * Takes clicks from redirects without making them wait, and writes them in batches from one
 * background thread.
 *
 * <p>The queue is bounded: if the database cannot keep up, extra clicks are dropped and counted
 * rather than filling the memory. Losing some statistics is better than losing the redirects.
 */
@Component
public class ClickRecorder implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(ClickRecorder.class);
	private static final int MAX_BATCH = 500;
	private static final int MAX_ATTEMPTS = 3;

	private final ClickRepository repository;
	private final BlockingQueue<ClickEvent> queue;
	private final Counter dropped;

	private volatile boolean running;
	private Thread worker;

	ClickRecorder(ClickRepository repository, MeterRegistry metrics, @Value("${app.click-queue-capacity}") int capacity) {
		this.repository = repository;
		this.queue = new ArrayBlockingQueue<>(capacity);
		this.dropped = metrics.counter("clicks.dropped");
		metrics.gaugeCollectionSize("clicks.queued", List.of(), queue);
	}

	/** Never blocks and never throws, so a redirect cannot fail because of statistics. */
	public void record(ClickEvent click) {
		if (!queue.offer(click)) {
			dropped.increment();
		}
	}

	/** Runs on the worker thread until {@link #stop()}, then empties the queue. */
	private void work() {
		double droppedBefore = 0;
		while (running || !queue.isEmpty()) {
			List<ClickEvent> batch = nextBatch();
			if (!batch.isEmpty()) {
				write(batch);
			}
			if (dropped.count() > droppedBefore) {
				log.warn("Click queue was full, dropped {} clicks", (long) (dropped.count() - droppedBefore));
				droppedBefore = dropped.count();
			}
		}
	}

	/**
	 * Waits for one click, then takes everything else already waiting. Batches size themselves: while
	 * one insert runs, more clicks queue up, so the busier it gets the larger the batches become.
	 */
	private List<ClickEvent> nextBatch() {
		List<ClickEvent> batch = new ArrayList<>();
		try {
			ClickEvent first = queue.poll(500, TimeUnit.MILLISECONDS);
			if (first != null) {
				batch.add(first);
				queue.drainTo(batch, MAX_BATCH - 1);
			}
		}
		catch (InterruptedException e) {
			running = false; // finish what is queued, then end
		}
		return batch;
	}

	private void write(List<ClickEvent> batch) {
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			try {
				repository.insertAll(batch);
				return;
			}
			catch (DataAccessException | TransactionException e) {
				log.warn("Saving {} clicks failed (attempt {} of {}): {}", batch.size(), attempt, MAX_ATTEMPTS, e.toString());
				pause(attempt * 200L);
			}
		}
		dropped.increment(batch.size());
	}

	private static void pause(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public synchronized void start() {
		running = true;
		worker = new Thread(this::work, "click-writer");
		worker.start();
	}

	/** On shutdown, give the worker time to save what is still queued. */
	@Override
	public synchronized void stop() {
		running = false;
		try {
			worker.join(10_000);
			if (worker.isAlive()) {
				log.error("Shutting down with about {} clicks unsaved", queue.size());
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public boolean isRunning() {
		return running;
	}

	/** Lower than the web server's phase: start before it accepts requests, stop after its last one. */
	@Override
	public int getPhase() {
		return 0;
	}
}
