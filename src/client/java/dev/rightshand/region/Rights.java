package dev.rightshand.region;

public enum Rights {
	/** Nothing is known yet. The hand stays visible. */
	UNKNOWN, ALLOWED, DENIED;

	static Rights of(boolean allowed) {
		return allowed ? ALLOWED : DENIED;
	}
}
