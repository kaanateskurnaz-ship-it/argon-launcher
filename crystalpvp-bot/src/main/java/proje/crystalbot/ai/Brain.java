package proje.crystalbot.ai;

import java.util.Comparator;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import proje.crystalbot.bot.BotPlayer;
import proje.crystalbot.bot.BotSettings;

/** Botun her tick çalışan karar döngüsü: gör, seç, nişan al, tıkla, yürü. */
public final class Brain {
	private static final double SIGHT = 64.0;
	private static final double FIGHT_DISTANCE = 3.0;
	private static final double SAFE_DISTANCE = 9.0;

	private final BotPlayer bot;
	private final Aim aim;
	private final Hands hands;
	private final Mover mover;
	private int clickTimer;
	private int pearlTimer;
	private int anchorMoodTimer;
	private boolean anchorMood;
	private boolean retreating;

	/** Test ve istatistik için sayaçlar. */
	public int crystalsPlaced;
	public int crystalsBroken;
	public int anchorsBlown;
	public int meleeHits;
	public int applesEaten;
	private long thinkNanos;
	private int thinkTicks;

	public Brain(BotPlayer bot) {
		this.bot = bot;
		this.aim = new Aim(bot);
		this.hands = new Hands(bot);
		this.mover = new Mover(bot);
	}

	public void tick() {
		long start = System.nanoTime();
		this.think();
		this.thinkNanos += System.nanoTime() - start;
		this.thinkTicks++;
	}

	/** Bir tick'lik kararın ortalama süresi, milisaniye. */
	public double averageMillis() {
		return this.thinkTicks == 0 ? 0.0 : this.thinkNanos / 1.0E6 / this.thinkTicks;
	}

	private void think() {
		if (this.clickTimer > 0) {
			this.clickTimer--;
		}
		if (this.pearlTimer > 0) {
			this.pearlTimer--;
		}
		this.hands.tick();
		ServerPlayer foe = this.findFoe();
		if (foe == null || this.bot.settings().paused) {
			this.mover.stop();
			if (foe != null) {
				this.aim.at(foe.getEyePosition());
			}
			return;
		}
		this.fight(foe);
	}

	private @Nullable ServerPlayer findFoe() {
		BotSettings settings = this.bot.settings();
		return this.bot.level().players().stream()
			.filter(p -> p != this.bot && p.isAlive() && EntitySelector.NO_CREATIVE_OR_SPECTATOR.test(p))
			.filter(p -> settings.opponent == null ? !(p instanceof BotPlayer) : p.getUUID().equals(settings.opponent))
			.filter(p -> p.distanceToSqr(this.bot) < SIGHT * SIGHT)
			.min(Comparator.comparingDouble(p -> p.distanceToSqr(this.bot)))
			.orElse(null);
	}

	private void fight(ServerPlayer foe) {
		Skill skill = this.bot.settings().skill;
		if (--this.anchorMoodTimer <= 0) {
			this.anchorMoodTimer = 40 + this.bot.getRandom().nextInt(40);
			this.anchorMood = this.bot.getRandom().nextFloat() < skill.anchorChance;
		}
		boolean totem = this.hands.protectedByTotem();
		Surroundings blocks = new Surroundings(this.bot.level(), this.bot.blockPosition());
		Tactics tactics = new Tactics(this.bot, foe, blocks, totem);
		boolean swordReady = this.bot.getMainHandItem().is(Items.NETHERITE_SWORD) && this.bot.getAttackStrengthScale(0.5F) > 0.9F;
		// yerken tıklayamaz, saldırı aramaya gerek yok
		Tactics.Option option = this.bot.isUsingItem() ? null : tactics.best(this.anchorMood, swordReady);
		double distance = foe.distanceTo(this.bot);

		float health = tactics.myHealth();
		boolean weak = !totem && health < 14.0F || health < 7.0F;
		this.retreating = weak || this.retreating && health < 14.0F && !totem;

		if (this.bot.isUsingItem()) {
			this.aim.at(foe.getEyePosition());
		} else if (option != null && (!this.retreating || option.score() > 6.0 || option.kind() == Tactics.Kind.BREAK)) {
			if (this.perform(option, skill)) {
				// tık blokları değiştirmiş olabilir
				blocks = new Surroundings(this.bot.level(), this.bot.blockPosition());
			}
		} else if (this.wantsApple(health) && this.clickTimer == 0 && this.hands.hold(Items.GOLDEN_APPLE)) {
			if (Clicker.use(this.bot)) {
				this.applesEaten++;
			}
		} else if (!this.retreating && distance > 10.0 && this.throwPearl(foe)) {
			this.click(skill);
		} else {
			this.aim.at(foe.getEyePosition());
			if (this.clickTimer == 0) {
				this.hands.hold(Items.NETHERITE_SWORD);
			}
		}

		Vec3 danger = tactics.dangerLoss() > 3.0F ? tactics.danger() : null;
		this.mover.around(blocks, foe.position(), this.retreating ? SAFE_DISTANCE : FIGHT_DISTANCE, danger);
	}

	private boolean wantsApple(float health) {
		return health < 14.0F && this.hands.has(Items.GOLDEN_APPLE) && !this.bot.getCooldowns().isOnCooldown(Items.GOLDEN_APPLE.getDefaultInstance());
	}

	/** Nişan alır, nişangâh hedefteyse tıklar; tıkladıysa true. */
	private boolean perform(Tactics.Option option, Skill skill) {
		this.aim.at(option.aim());
		if (this.clickTimer > 0) {
			return false;
		}
		HitResult seen = Clicker.crosshair(this.bot);
		boolean done = switch (option.kind()) {
			case BREAK -> {
				if (!(seen instanceof EntityHitResult hit) || hit.getEntity() != option.entity()) {
					yield false;
				}
				Clicker.attack(this.bot, hit.getEntity());
				this.crystalsBroken++;
				yield true;
			}
			case MELEE -> {
				if (!(seen instanceof EntityHitResult hit) || hit.getEntity() != option.entity()) {
					yield false;
				}
				Clicker.attack(this.bot, hit.getEntity());
				this.meleeHits++;
				yield true;
			}
			case CRYSTAL -> {
				if (this.clickBlock(option, seen, Items.END_CRYSTAL)) {
					this.crystalsPlaced++;
					yield true;
				}
				yield false;
			}
			case BASE -> this.clickBlock(option, seen, Items.OBSIDIAN);
			case ANCHOR -> this.clickBlock(option, seen, Items.RESPAWN_ANCHOR);
			case CHARGE -> this.clickBlock(option, seen, Items.GLOWSTONE);
			case BLOW -> {
				if (this.clickBlock(option, seen, Items.NETHERITE_SWORD)) {
					this.anchorsBlown++;
					yield true;
				}
				yield false;
			}
		};
		if (done) {
			this.click(skill);
		}
		return done;
	}

	/** Nişangâh planlanan yüzeydeyse eşyayı ele alıp sağ tıklar. */
	private boolean clickBlock(Tactics.Option option, HitResult seen, net.minecraft.world.item.Item item) {
		BlockHitResult plan = option.click();
		if (!(seen instanceof BlockHitResult hit) || hit.getType() == HitResult.Type.MISS || !hit.getBlockPos().equals(plan.getBlockPos())) {
			return false;
		}
		boolean placing = option.kind() == Tactics.Kind.BASE || option.kind() == Tactics.Kind.ANCHOR;
		if (placing && hit.getDirection() != plan.getDirection()) {
			return false;
		}
		return this.hands.hold(item) && Clicker.useOn(this.bot, hit);
	}

	private void click(Skill skill) {
		this.clickTimer = skill.clickDelay + (skill.clickJitter > 0 ? this.bot.getRandom().nextInt(skill.clickJitter + 1) : 0);
	}

	private boolean throwPearl(ServerPlayer foe) {
		if (this.pearlTimer > 0 || this.clickTimer > 0 || !this.hands.has(Items.ENDER_PEARL) || !this.bot.onGround()) {
			return false;
		}
		Float pitch = PearlAim.pitch(this.bot.getEyePosition(), foe.position());
		if (pitch == null) {
			return false;
		}
		Vec3 d = foe.position().subtract(this.bot.position());
		float yaw = (float)(Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90.0F;
		this.aim.rotate(yaw, pitch);
		if (Math.abs(Mth.wrapDegrees(yaw - this.bot.getYRot())) > 3.0F || Math.abs(pitch - this.bot.getXRot()) > 2.0F) {
			return false;
		}
		if (this.hands.hold(Items.ENDER_PEARL) && Clicker.use(this.bot)) {
			this.pearlTimer = 100;
			return true;
		}
		return false;
	}
}
