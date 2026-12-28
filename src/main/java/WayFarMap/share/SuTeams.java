package WayFarMap.share;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;

import serverutils.lib.data.ForgePlayer;
import serverutils.lib.data.ForgeTeam;
import serverutils.lib.data.Universe;

/** ServerUtilities teams. Only touched when ServerUtilities is installed. */
final class SuTeams {

    private SuTeams() {}

    /** Id of the player's team (stable across restarts), or null without a team. */
    static String teamId(EntityPlayerMP player) {
        ForgeTeam team = team(player);
        return team == null ? null : team.getUIDCode();
    }

    /** Online members of the player's team, the player included; empty without a team. */
    static List<EntityPlayerMP> onlineTeammates(EntityPlayerMP player) {
        ForgeTeam team = team(player);
        return team == null ? Collections.emptyList() : team.getOnlineMembers();
    }

    static Set<UUID> members(String teamId) {
        Universe universe = Universe.getNullable();
        if (universe == null || !Universe.loaded()) return Collections.emptySet();
        ForgeTeam team = universe.getTeam(teamId);
        if (team == null || !team.isValid() || !teamId.equals(team.getUIDCode())) return Collections.emptySet();
        Set<UUID> members = new HashSet<>();
        for (ForgePlayer player : team.getMembers()) members.add(player.getId());
        return members;
    }

    private static ForgeTeam team(EntityPlayerMP player) {
        Universe universe = Universe.getNullable();
        if (universe == null) {
            return null;
        }
        ForgePlayer forgePlayer = universe.getPlayer(player);
        return forgePlayer != null && forgePlayer.hasTeam() && forgePlayer.team.isValid() ? forgePlayer.team : null;
    }
}
