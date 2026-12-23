package dev.rightshand.render;

/** On every player model, because armor uses the same class. Only the body itself loses its arms, armor is never touched. */
public interface PlayerBody {
	void rightshand$setBody();
}
