package dlindustries.uk.daduncs.module.setting;

import java.util.function.Supplier;

public final class Status extends Setting<Status> {
	public record Value(String subject, String message, int color) {
		public String text() {
			return subject + " - " + message;
		}
	}

	private final Supplier<Value> source;

	public Status(CharSequence name, Supplier<Value> source) {
		super(name);
		this.source = source;
	}

	public Value value() {
		return source.get();
	}
}
