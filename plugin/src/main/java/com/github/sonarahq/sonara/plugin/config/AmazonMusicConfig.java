package com.github.sonarahq.sonara.plugin.config;


public class AmazonMusicConfig {

	private int searchLimit = 10;
	private String apiUrl;

	public String getApiUrl() {
		return this.apiUrl;
	}

	public void setApiUrl(String apiUrl) {
		this.apiUrl = apiUrl;
	}

	public int getSearchLimit() {
		return this.searchLimit;
	}

	public void setSearchLimit(int searchLimit) {
		this.searchLimit = searchLimit;
	}
}
