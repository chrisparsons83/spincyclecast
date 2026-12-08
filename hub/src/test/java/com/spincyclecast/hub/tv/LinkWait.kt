package com.spincyclecast.hub.tv

import kotlin.time.Duration.Companion.seconds

/** How long a test waits on the real link or ride; generous so a loaded CI runner passes, as a pass never waits it out. */
internal val WAIT = 15.seconds
