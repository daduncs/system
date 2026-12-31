package dlindustries.uk.daduncs.module.modules.crystal;

final class TotemDelay {
	private int readyTick;
	private long readyNanos;
	private boolean timed;

	void startTicks(int tick, int ticks) {
		timed = false;
		readyTick = tick + ticks;
	}

	void startMillis(long nowNanos, long millis) {
		timed = true;
		readyNanos = nowNanos + millis * 1_000_000L;
	}

	boolean ready(int tick, long nowNanos) {
		return timed ? nowNanos - readyNanos >= 0 : tick - readyTick >= 0;
	}
}
