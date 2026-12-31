package com.deadgielinor.runelite;

import com.deadgielinor.progression.ChallengeSession;
import com.deadgielinor.progression.ProgressState;
import com.deadgielinor.progression.RollSource;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.Locale;
import java.util.Map;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.PluginPanel;

final class DeadGielinorPanel extends PluginPanel
{
	private final JLabel status = new JLabel("Waiting for a reviewed catalog");
	private final JButton roll = new JButton("Resurrect NPC");
	private final JButton catalogButton = new JButton("Open catalog");
	private final JButton reset = new JButton("Reset progress");

	DeadGielinorPanel(DeadGielinorPlugin plugin, CatalogWindow window)
	{
		// Unwrapped, so the panel fills the sidebar and SOUTH is the very bottom.
		super(false);
		setLayout(new BorderLayout());
		setBorder(new EmptyBorder(10, 10, 10, 10));
		setBackground(ColorScheme.DARK_GRAY_COLOR);
		JPanel controls = new JPanel(new GridLayout(0, 1, 0, 6));
		controls.add(new JLabel("Dead Gielinor"));
		controls.add(status);
		controls.add(roll);
		controls.add(catalogButton);
		add(controls, BorderLayout.NORTH);
		add(reset, BorderLayout.SOUTH);
		roll.setEnabled(false);
		reset.setEnabled(false);
		roll.addActionListener(event -> plugin.requestRoll());
		reset.addActionListener(event -> plugin.requestReset());
		catalogButton.addActionListener(event -> window.setOpen(!window.isOpen()));
	}

	void update(ChallengeSession.Snapshot snapshot, String message, boolean canRoll)
	{
		String breakdown = snapshot == null ? null : breakdown(snapshot.getState());
		SwingUtilities.invokeLater(() ->
		{
			status.setToolTipText(breakdown);
			status.setText(message);
			roll.setEnabled(canRoll);
			reset.setEnabled(snapshot != null);
		});
	}

	private static String breakdown(ProgressState state)
	{
		Map<RollSource, Integer> completions = state.getCompletions();
		return String.format(Locale.ROOT, "Rolls earned: %d (skills %d, quests %d, diaries %d, combat %d)",
			state.getEarnedRolls(),
			state.getEarnedRolls() - RollSource.rolls(completions),
			RollSource.rolls(completions, RollSource.Category.QUESTS),
			RollSource.rolls(completions, RollSource.Category.DIARIES),
			RollSource.rolls(completions, RollSource.Category.COMBAT));
	}
}
