package dev.femboyware.module.larp;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * What the laptop's Mail and Calendar show. Mail: an inbox of the life you're living (wires landing,
 * the car being delivered, the jet booked, the watch in from the boutique, the accountant's numbers),
 * a few days of it to start and a new one every few minutes after. Calendar: each day's plans, the
 * same every time you look at that day. All made up, and only on your screen.
 */
final class Mailbox {
	private Mailbox() {
	}

	static final class Mail {
		final String from, address, subject, body;
		final long time;
		final int color;
		boolean read, starred;

		Mail(String from, String address, String subject, String body, long time, int color) {
			this.from = from;
			this.address = address;
			this.subject = subject;
			this.body = body;
			this.time = time;
			this.color = color;
		}

		/** The body's first line, for the inbox list. */
		String preview() {
			String flat = body.replace('\n', ' ').replaceAll(" +", " ").trim();
			return flat.length() > 90 ? flat.substring(0, 90) : flat;
		}
	}

	private static final List<Mail> INBOX = new ArrayList<>();
	private static final Random RANDOM = new Random();
	private static long nextAt;
	private static String filledFor;

	/** The inbox, newest first, for {@code me}: started on first look, with anything new that's come in since. */
	static List<Mail> inbox(String me) {
		long now = System.currentTimeMillis();
		if (!me.equals(filledFor)) {
			INBOX.clear();
			filledFor = me;
			// A few days' worth already in, the newest few not read yet
			Random seeded = new Random(me.hashCode() * 31L + LocalDate.now().toEpochDay());
			long t = now - 3 * 86_400_000L;
			while (t < now - 600_000) {
				INBOX.add(0, make(me, seeded, t));
				t += 3_600_000 + (long) (seeded.nextDouble() * 18_000_000);
			}
			for (int i = 0; i < INBOX.size(); i++) INBOX.get(i).read = i >= 4;
			nextAt = now + 60_000 + (long) (RANDOM.nextDouble() * 120_000);
		}
		return INBOX;
	}

	/** A new mail if one's due: returns it (to announce), or null. */
	static Mail arrive(String me) {
		inbox(me);
		long now = System.currentTimeMillis();
		if (now < nextAt) return null;
		nextAt = now + 150_000 + (long) (RANDOM.nextDouble() * 240_000);
		Mail mail = make(me, RANDOM, now);
		INBOX.add(0, mail);
		if (INBOX.size() > 80) INBOX.remove(INBOX.size() - 1);
		return mail;
	}

	static int unread() {
		int n = 0;
		for (Mail mail : INBOX) if (!mail.read) n++;
		return n;
	}

	static void archive(Mail mail) {
		INBOX.remove(mail);
	}

	// ---------------------------------------------------------------- the mail itself

	private static final String[] CARS = {"SF90 Stradale", "Huracán STO", "Chiron Sport", "G 63 Brabus", "Cullinan Black Badge", "Revuelto", "296 GTB", "Urus Performante"};
	private static final String[] WATCHES = {"Daytona \"Rainbow\"", "Royal Oak Jumbo", "Nautilus 5711", "RM 11-03", "Day-Date 40 in platinum", "Aquanaut Luce"};
	private static final String[] CITIES = {"Dubai", "Monaco", "Miami", "Ibiza", "Tokyo", "Mykonos", "Aspen", "St. Barts", "London", "Los Angeles"};
	private static final String[] HOMES = {"the penthouse on 57th", "the villa in Cap Ferrat", "the Malibu beach house", "the Palm Jumeirah villa", "the Aspen chalet", "the Bel Air estate"};
	private static final String[] YACHTS = {"Serenity", "Aurora", "Black Pearl", "Solaris", "Moonlight", "Le Grand Bleu"};

	private static Mail make(String me, Random r, long time) {
		String name = me.isEmpty() ? "there" : me;
		String ref = Long.toString(100_000 + r.nextInt(899_999));
		return switch (r.nextInt(12)) {
			case 0 -> {
				long amount = round(r, 250_000, 9_000_000);
				yield new Mail("Private Banking", "wires@privatebanking.com", "Incoming wire received: " + LedgerModule.usd(amount),
					"Dear " + name + ",\n\nAn incoming wire of " + LedgerModule.usd(amount) + " has been credited to your account ending 4417.\n\nReference: INV-" + ref
						+ "\nValue date: today\n\nYour available balance has been updated.\n\nPrivate Client Services", time, 0xFF0B3D91);
			}
			case 1 -> {
				String car = pick(r, CARS);
				yield new Mail("Exotic Motors Concierge", "concierge@exoticmotors.co", "Your " + car + " is ready for delivery",
					"Hi " + name + ",\n\nGreat news: your " + car + " has cleared final inspection and detailing. The enclosed carrier can have it at your door tomorrow morning.\n\nPaid in full. Plates and registration are in the glovebox.\n\nReply with a time that suits and we'll make it happen.\n\nMarco, your client advisor", time, 0xFFD4402B);
			}
			case 2 -> {
				String to = pick(r, CITIES);
				yield new Mail("Jet Charter Desk", "flights@jetcharterdesk.com", "Flight confirmed: Teterboro to " + to,
					"Good afternoon " + name + ",\n\nYour flight to " + to + " is confirmed.\n\nAircraft: Gulfstream G650ER, tail N" + (100 + r.nextInt(899)) + "FW\nWheels up: " + (6 + r.nextInt(5)) + ":00 PM\nPassengers: " + (2 + r.nextInt(9)) + "\n\nCatering: as last time, with extra Dom on board.\nA car will collect you 45 minutes before departure.\n\nSafe travels.", time, 0xFF1C2A3A);
			}
			case 3 -> {
				String watch = pick(r, WATCHES);
				yield new Mail("The Watch Boutique", "clienteling@thewatchboutique.com", "Your " + watch + " has arrived",
					"Dear " + name + ",\n\nThe " + watch + " you were waitlisted for has arrived, and it's yours. We've set it aside under your name.\n\nCome by whenever suits you, or we can bring it to you.\n\nWarm regards,\nAmelia", time, 0xFF1F6B4E);
			}
			case 4 -> {
				int up = 18 + r.nextInt(240);
				yield new Mail("Morgan & Hale Accountants", "partners@morganhale.com", "Quarterly summary: net worth up " + up + "%",
					"Hi " + name + ",\n\nAttached is this quarter's summary. In short: net worth up " + up + "% on last quarter, driven by the crypto book and the property portfolio.\n\nTax position is optimised and the offshore structure is in order.\n\nShall we set up a call to go through it?\n\nDaniel Hale", time, 0xFF5A4FCF);
			}
			case 5 -> {
				int orders = 40 + r.nextInt(900);
				long sales = round(r, 8_000, 260_000);
				yield new Mail("Shopify", "no-reply@shopify.com", "Your store had " + orders + " orders today",
					"Congratulations " + name + "!\n\nYour store made " + LedgerModule.usd(sales) + " in sales across " + orders + " orders today, your best day this month.\n\nTop product sold out twice. Consider restocking.\n\nThe Shopify team", time, 0xFF5E8E3E);
			}
			case 6 -> {
				String home = pick(r, HOMES);
				long price = round(r, 4_000_000, 60_000_000);
				yield new Mail("Coastline Estates", "offers@coastline-estates.com", "Offer accepted on " + home,
					"Dear " + name + ",\n\nThe sellers have accepted your all cash offer of " + LedgerModule.usd(price) + " on " + home + ".\n\nClosing is scheduled for next week. The keys will be waiting for you.\n\nCongratulations!\nIsabella Moreau", time, 0xFF2D7FA8);
			}
			case 7 -> {
				long round = round(r, 2_000_000, 40_000_000);
				yield new Mail("Investor Relations", "ir@" + name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "") + "capital.com", "Round closed: " + LedgerModule.usd(round) + " committed",
					"Team,\n\nWe've closed the round at " + LedgerModule.usd(round) + ", oversubscribed " + (2 + r.nextInt(4)) + "x. Funds land by Friday.\n\nThanks to " + name + " for leading this one.\n\nIR", time, 0xFF333A44);
			}
			case 8 -> {
				double btc = 0.5 + r.nextInt(60) + r.nextDouble();
				yield new Mail("Coinbase", "no-reply@coinbase.com", String.format(java.util.Locale.US, "You received %.4f BTC", btc),
					String.format(java.util.Locale.US, "You just received %.4f BTC.%n%nIt's in your Coinbase account now, ready to trade, send or hold.%n%nCoinbase", btc), time, 0xFF0052FF);
			}
			case 9 -> {
				String yacht = pick(r, YACHTS);
				String port = pick(r, CITIES);
				yield new Mail("Marina Concierge", "berths@marinaconcierge.com", "Berth reserved for M/Y " + yacht,
					"Dear " + name + ",\n\nWe've reserved the front berth in " + port + " for M/Y " + yacht + " this weekend. Crew and provisioning are arranged.\n\nThe tender will meet you at the dock.\n\nBon voyage!", time, 0xFF2A6F97);
			}
			case 10 -> {
				int seats = 6 + r.nextInt(14);
				yield new Mail("Chef Laurent", "laurent@privatechef.co", "Menu for Saturday's dinner",
					"Bonsoir " + name + ",\n\nFor " + seats + " guests on Saturday I'm thinking:\n\nWagyu tartare with caviar\nLobster thermidor\nA5 striploin, truffle jus\nGold leaf chocolate soufflé\n\nThe sommelier is pairing it with the '96 Pétrus from your cellar.\n\nLaurent", time, 0xFF8A5A2B);
			}
			default -> {
				long limit = round(r, 1_000_000, 50_000_000);
				yield new Mail("Black Card Services", "concierge@blackcardservices.com", "Your spending limit has been raised",
					"Dear " + name + ",\n\nIn recognition of your account, your card's limit is now " + LedgerModule.usd(limit) + ".\n\nYour concierge is available around the clock, for tables, tickets, travel, anything.\n\nCardmember Services", time, 0xFF111111);
			}
		};
	}

	private static long round(Random r, long low, long high) {
		long v = low + (long) (r.nextDouble() * (high - low));
		long unit = v >= 1_000_000 ? 10_000 : v >= 100_000 ? 1_000 : 100;
		return v / unit * unit;
	}

	private static String pick(Random r, String[] from) {
		return from[r.nextInt(from.length)];
	}

	// ---------------------------------------------------------------- the calendar

	record Event(int startMinutes, int lengthMinutes, String title, String where, int color) {
		String when() {
			return clock(startMinutes) + " – " + clock(startMinutes + lengthMinutes);
		}

		private static String clock(int minutes) {
			int h = minutes / 60 % 24, m = minutes % 60;
			return (h % 12 == 0 ? 12 : h % 12) + (m == 0 ? "" : String.format(java.util.Locale.US, ":%02d", m)) + (h < 12 ? " AM" : " PM");
		}
	}

	private static final Object[][] PLANS = {
		{"Board meeting", "HQ, 40th floor", 0xFF5A4FCF, 60},
		{"Call with investors", "Zoom", 0xFF2D7FA8, 45},
		{"Pilates with Sofia", "Home gym", 0xFF3FAE6A, 60},
		{"Lunch at the club", "Members' dining room", 0xFFC9A14A, 90},
		{"Jet to %CITY%", "Teterboro, FBO", 0xFF1C2A3A, 240},
		{"Car delivery: %CAR%", "Home", 0xFFD4402B, 30},
		{"Watch pickup", "The Watch Boutique", 0xFF1F6B4E, 30},
		{"Tax call with Daniel", "Phone", 0xFF8E8E93, 30},
		{"Yacht day", "Marina, berth 1", 0xFF2A6F97, 300},
		{"Dinner with the team", "Nobu, private room", 0xFFE0559A, 120},
		{"Spa", "Four Seasons", 0xFF9C6ADE, 90},
		{"Charity gala", "The Met", 0xFFC9A14A, 180},
		{"Property viewing", "%HOME%", 0xFF2D7FA8, 60},
		{"Coffee with a founder", "Blue Bottle", 0xFF8A5A2B, 45},
		{"Haircut", "Barber, at home", 0xFF636369, 30},
		{"Shoot for the brand", "Studio 4", 0xFFE0559A, 120},
	};

	/** One day's plans, in order: always the same for the same day. */
	static List<Event> day(LocalDate date) {
		Random r = new Random(date.toEpochDay() * 7919L);
		int count = 2 + r.nextInt(4);
		List<Event> events = new ArrayList<>();
		int at = (8 + r.nextInt(3)) * 60;
		java.util.Set<Integer> used = new java.util.HashSet<>();
		for (int i = 0; i < count && at < 22 * 60; i++) {
			int pick;
			do pick = r.nextInt(PLANS.length);
			while (!used.add(pick));
			Object[] plan = PLANS[pick];
			String title = ((String) plan[0]).replace("%CITY%", pick(r, CITIES)).replace("%CAR%", pick(r, CARS));
			String where = ((String) plan[1]).replace("%HOME%", pick(r, HOMES));
			int length = (Integer) plan[3];
			events.add(new Event(at, length, title, where, (Integer) plan[2]));
			at += length + (2 + r.nextInt(8)) * 15;
		}
		return events;
	}

	static LocalDate today() {
		return LocalDate.now(ZoneId.systemDefault());
	}
}
