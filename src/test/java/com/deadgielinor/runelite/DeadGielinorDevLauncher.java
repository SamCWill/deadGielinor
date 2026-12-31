package com.deadgielinor.runelite;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

public final class DeadGielinorDevLauncher
{
	private DeadGielinorDevLauncher()
	{
	}

	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(DeadGielinorPlugin.class);
		RuneLite.main(args);
	}
}
