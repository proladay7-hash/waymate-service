package com.waymate.service.common;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Postpones work until the database has really stored the change. */
public final class AfterCommit {

	private AfterCommit() {
	}

	/**
	 * Runs the task after the current transaction is committed, never when it is rolled back, and at once when
	 * there is no transaction.
	 *
	 * <p>For caches and messages only. The transaction is over at that point, so writes to the database would
	 * be lost: use the outbox, or an event with a {@code @TransactionalEventListener}, for those.
	 */
	public static void run(Runnable task) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			task.run();
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				task.run();
			}
		});
	}
}
