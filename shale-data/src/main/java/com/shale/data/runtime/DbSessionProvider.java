package com.shale.data.runtime;

import java.sql.Connection;

public interface DbSessionProvider {
	Connection requireConnection();
}
