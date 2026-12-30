package erekirassistant.sector;

import mindustry.Vars;
import mindustry.content.Items;
import mindustry.game.MapObjectives.MapObjective;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.type.Sector;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.List;

/** Reads current Erekir sector, game mode, map objectives, and early-economy state. */
public final class SectorContext {
    public final String sectorName;
    public final String modeLabel;
    public final List<String> objectives;
    public final boolean attackMode;
    public final boolean wavesEnabled;
    public final boolean fogEnabled;
    public final boolean earlyEconomy;

    private SectorContext(
        String sectorName,
        String modeLabel,
        List<String> objectives,
        boolean attackMode,
        boolean wavesEnabled,
        boolean fogEnabled,
        boolean earlyEconomy
    ) {
        this.sectorName = sectorName;
        this.modeLabel = modeLabel;
        this.objectives = objectives;
        this.attackMode = attackMode;
        this.wavesEnabled = wavesEnabled;
        this.fogEnabled = fogEnabled;
        this.earlyEconomy = earlyEconomy;
    }

    public static SectorContext capture(Team team) {
        if (Vars.state == null || Vars.state.rules == null) {
            return new SectorContext("Неизвестно", "Ожидание карты", List.of(), false, false, false, true);
        }

        Sector sector = Vars.state.getSector();
        if (sector == null) sector = Vars.state.rules.sector;

        String name = (sector != null && sector.name() != null && !sector.name().isEmpty())
            ? sector.name()
            : "Пользовательская карта";

        boolean attack = Vars.state.rules.attackMode;
        boolean waves = Vars.state.rules.waves;
        boolean fog = Vars.state.rules.fog;

        String mode;
        if (attack && waves) {
            mode = "Штурм и оборона от волн";
        } else if (attack) {
            mode = "Штурм вражеских ядер";
        } else if (waves) {
            mode = "Оборона от волн (волна " + Vars.state.wave + ")";
        } else {
            mode = "Развитие и разведка";
        }

        List<String> objs = new ArrayList<>();
        if (Vars.state.rules.objectives != null && Vars.state.rules.objectives.all != null) {
            for (MapObjective obj : Vars.state.rules.objectives.all) {
                if (obj == null) continue;
                String text = obj.text();
                if (text != null && !text.isBlank()) {
                    objs.add(text.trim());
                    if (objs.size() >= 2) break;
                }
            }
        }

        if (objs.isEmpty()) {
            if (attack) {
                int enemyCores = countEnemyCores(team);
                objs.add(enemyCores > 0
                    ? "Уничтожить вражеские ядра (осталось: " + enemyCores + ")"
                    : "Укрепить базу и развить производство юнитов");
            } else if (waves) {
                objs.add("Отбить волны противника и развить добычу");
            } else {
                objs.add("Разведать сектор и наладить добычу ресурсов");
            }
        }

        CoreBuild core = team != null ? team.core() : null;
        boolean early = core == null || core.items.get(Items.beryllium) < 160;

        return new SectorContext(name, mode, List.copyOf(objs), attack, waves, fog, early);
    }

    private static int countEnemyCores(Team team) {
        if (Vars.state == null || Vars.state.teams == null) return 0;
        int count = 0;
        for (TeamData td : Vars.state.teams.getActive()) {
            if (td.team == team || td.team == Team.derelict || td.core() == null) continue;
            for (var c : td.cores) {
                if (FogHelper.isDiscovered(team, c.tileX(), c.tileY())) count++;
            }
        }
        return count;
    }
}
