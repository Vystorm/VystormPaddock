package at.esoren.vystormpaddock;

/**
 * An answer of the trust actions (1.20.0): the language key with its placeholder pairs. The command sends it as the
 * chat line, the trusted riders menu shows it as its status, so both run the same code. Pure.
 */
record Msg(boolean ok, String key, Object... args) {}
