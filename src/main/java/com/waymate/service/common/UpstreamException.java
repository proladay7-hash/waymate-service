package com.waymate.service.common;

/** An outside service did not answer. The message is shown to the rider. */
public class UpstreamException extends RuntimeException {

	public UpstreamException(String message) {
		super(message);
	}
}
