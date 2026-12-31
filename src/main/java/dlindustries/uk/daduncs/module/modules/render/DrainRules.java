package dlindustries.uk.daduncs.module.modules.render;

final class DrainRules {
	private DrainRules() {}

	static int speedLevel(double amount) {
		int level = (int) Math.round(amount / 0.2);
		return level > 0 && level <= 256 && Math.abs(amount - level * 0.2) < 0.00001 ? level : -1;
	}

	static String timer(int ticks) {
		if (ticks == -1) return "∞";
		int seconds = (int) ((Math.max(0, ticks) + 19L) / 20);
		return seconds / 60 + (seconds % 60 < 10 ? ":0" : ":") + seconds % 60;
	}

	static final class Hit {
		final int start;
		final int duration;
		final int amplifier;
		private boolean confirmed;
		private final boolean timed;

		Hit(int now, int duration, int amplifier, boolean alreadyActive, Hit previous) {
			this.start = now;
			this.duration = duration;
			this.amplifier = amplifier;

			timed = !alreadyActive || previous != null && previous.timed && previous.confirmed
					&& previous.amplifier == amplifier && previous.remaining(now) <= duration;
		}

		boolean keep(int now, boolean visible) {
			if (!visible) return !confirmed && now - start <= 5;
			confirmed = true;
			return duration == -1 || remaining(now) > 0;
		}

		int timedTicks(int now) {
			return confirmed && timed ? remaining(now) : 0;
		}

		int remaining(int now) {
			return duration == -1 ? -1 : Math.max(0, duration - (now - start));
		}

		String label(int now) {
			int ticks = timedTicks(now);
			return ticks == 0 ? "Active" : "~" + timer(ticks);
		}
	}

	static final class Milk {
		private int lastSip = Integer.MIN_VALUE;
		private boolean almostDone;

		boolean update(int now, boolean drinking, int ticksLeft, boolean emptyBucket, boolean effectsGone) {
			if (drinking) {
				almostDone = ticksLeft <= 3;
				lastSip = now;
				return false;
			}
			if (!almostDone || now - lastSip > 4 || !emptyBucket || !effectsGone) return false;
			almostDone = false;
			return true;
		}
	}
}
