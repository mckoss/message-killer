package com.mckoss.message_killer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassifierTest {
    private val classifier = Classifier()

    private val political = listOf(
        "Paid for by Smith for Congress. Chip in \$5 now before the midnight deadline: secure.actblue.com/x Reply STOP to quit",
        "BREAKING: Democrats just launched a 500%-MATCH! Rush \$10 now >> wnrd.us/abc STOP2END",
        "Your 2026 Official Presidential Survey is waiting. Your response is needed! Take the survey: bit.ly/xyz Txt STOP to opt out",
        "Republicans are about to lose the Senate. Donate today to stop them: winred.com/give",
        "Hi it's Jess with the DCCC. Can we count on you to pitch in \$15 for the campaign? Stop to end",
        "Election day is tomorrow! Find your polling place and vote: iwillvote.com Reply STOP to unsubscribe",
        "TRIPLE-MATCH ACTIVE: give \$25 today and it's matched 3x. Paid for by NRCC.",
    )

    // Notification previews from a real inbox (Oct 2026), exactly as visible
    // (truncated). The full text is usually even more obviously political.
    private val realInboxPreviews = listOf(
        "It's JB Pritzker. I'm 2X-matching every gift to Ready for the Fight to",
        "UPDATE: After leading in the polls for months, Democrats in MI, TX, A",
        "Angie Nixon here. Our legally required deadline is in 3 hrs. I hate",
        "It's Sherrod Brown. I'm sending one last Hail Mary request before our c",
        "It's Sherrod, sending a Hail Mary request before our end-of-quarter",
        "Amy Klobuchar here. This is the final end-of-quarter deadline befo",
        "NOBEL PEACE PRICE ANNOUNCEMENT\n\nRe: Dr. Fauci\n\nPlease read before next week's vote: dswhowin.org/l/uEel5Z\n\nEnd2End",
    )

    // Opt-out footer variants seen in a real export.
    @Test
    fun recognizesFooterVariants() {
        for (footer in listOf("STOPALL 2 end", "Stop2End", "Stop to End", "StopToEnd", "End2End", "Stop to stop", "Text STOP to quit", "Opt-Out at any time by replying STOP")) {
            assertTrue(footer, classifier.classify("Hello $footer").reasons.contains("Bulk-text opt-out footer"))
        }
    }

    // Long picture message (MMS) from a real inbox, names removed.
    @Test
    fun flagsLongBallotMeasureMms() {
        val text = """
            Hey — what do you think about our bus? Our goal is to hit the road traveling all across
            California talking with undecided voters about passing the first ever Billionaire Tax.
            Will you rush a donation? https://dem.secure-act.co/xxxx
            Will you pitch in ${'$'}15 or ${'$'}25 to directly fund our bus?
            Paid for by Tax the Ultra-Rich Now, Yes on 3 & 40, No on 41 & 42.
            Stop2End
        """.trimIndent()
        assertTrue(classifier.classify(text).isSpam)
    }

    private val normal = listOf(
        "Hey, are we still on for dinner tonight?",
        "Did you get my message about dinner?",
        "Did you vote for Sarah as team captain?",
        "The city council meeting is at 7, want to carpool?",
        "I'm running against the clock on this report, talk later",
        "I have a free copy of the book if you want it",
        "Get your free flu shot at the pharmacy this week",
        "Can you get me a quote for the kitchen remodel? Thanks",
        "The roof repair guy is coming Tuesday at 9",
        "Can you share your thoughts on the proposal by Friday?",
        "Can you endorse me on LinkedIn for project management?",
        "We're looking for 2 people to join the carpool on Monday",
        "Don't miss dinner tonight, I'm making lasagna",
        "Reminder: your appointment is today at 3pm. Reply C to confirm",
        "Your prescription is ready. Pick up today before 6pm",
        "Your refund of \$20 was issued as store credit to your account.",
        "How many votes did the HOA proposal get?",
        "Hi Mom. Running late, home by 7.",
        "Looking for people to join our pickleball group on Saturday",
        "Your verification code is 482913. Don't share it with anyone.",
        "G-123456 is your Google verification code.",
        "Your package has been delivered. Reply STOP to unsubscribe.",
        "Did you vote yet? The line at the school was long lol",
        "Mom's birthday is Saturday, can you chip in for the cake?",
        "Your Chase account: a payment of \$45.00 posted today.",
        "Hey, it's Adam. Running 10 minutes late!",
        "Jamie Lee here, your dental appointment is confirmed for Tuesday.",
        "The quarterly report deadline moved to Friday.",
        "HAPPY BIRTHDAY MOM!! Love you",
    )

    // More political texts that got through (Oct 2026), links shortened.
    private val morePolitical = listOf(
        "Jane Doe is a member of our community who has dedicated years to serving our community from Kirkland City Hall to the State Legislature.\n\nHer work has focused on adding more homes, investing in quality education, and providing tax-relief for working Washington families.\n\nReturn your ballot and vote Jane Doe by Nov 3.",
        "Vote Yes on Prop 1! Return your ballot by Nov 3",
        "I'm running against Speaker Johnson. Help me put up billboards telling folks how he's refused to help Epstein victims. xx4la.com/l/xxxxxx\n\nConrad\nEnd2End",
        "Hi, it's Public Policy Polling! We wanted to give one last chance to share your opinions on WA issues: www.research.net/r/XXXXXXXX?N=0000000000 STOPALL 2 end",
        "John Roe is humbly and respectfully asking if you can personally endorse his campaign. We're looking for 20,000 people to add their names before the Election on November 3rd. It's a small act but it shows how strong this team really is. Link here: \n\nhttps://johnroeaz.com/xxxx\n\nStop to End",
        "Jane Doe (D) 47%\nJohn Roe (R) 48%\n\nWe are dangerously close to winning FL's senate race. Chip in even \$1 https://xx4fl.com/l/xxxx\n\nJane\nEnd2End",
        "Final hours to chip in before the deadline! Donate now",
        "Alex, you've been selected for a 1-min survey. Your input directly shapes Democratic strategy. Will you take it? http://s.alchemer.com/s3/xxxx?source=XXXX\n-PP,\nStop to End",
        "Hi Alex, I'm Sam w/ Contest Every Race. We're looking for folks in King County to help their local Dems. Want more info?\nStop to End",
        "Team Jane Doe: John Roe lost by just 20,217 votes in 2024. Keep Michigan blue by chipping in today. \n\nhttps://janeforsenate.co/xxxx\n\nStop to end",
        "Mike, the GOP is FALLING APART!\n\nWe only need to FLIP 4 seats to win! We're still \$10,473 short with only 24 hours left until our weekly fundraising deadline. Please pitch in something generous (300% MATCHED) >>> https://example.win/l/xxxxx\n\nTime is running out,\n\nCongressional Black Caucus PAC\n\nText STOP to quit",
        "Hello, it's Research-Polls! We are conducting a study on local issues in Washington. Your response is voluntary and will be kept strictly confidential! Let us know your thoughts and what you would like to see changed: https://example.com/xxxx You may Opt-Out at any time by replying STOP. Want to receive studies in the future? Reply YES",
        "Hi, I am Mia from US Speaks. We're polling WA residents. Can you answer a 4-question poll?\n\n1) Yes\n2) No (or QUIT Survey)",
        "BOYCOTT: TV Networks Stop Coverage of Trump Over Media Ban\n\nDo you support the media's historic BOYCOTT of Trump?\n\nY / N: dem-action.org/l/xxxxx\n\nDAC\nStop2End",
        "BREAKING: Steve Kornacki's SHOCKING prediction about House control. Read more: house-dem-victory.org/l/xxxxx\n\nHDV\nStop2End",
        "My last-ditch request. - James Talarico\n\nI'll be blunt: We're at risk of falling short tonight. If it happens, we'll be forced to make budget cuts. That's a risk we can't afford. So we need folks who want to flip Texas to give in the next hour. Use this link: i.example.com/xxxx\n\nStop2End",
        "I'm Martin O'Malley, former Social Security Administration commissioner. I'm asking for your help to defend Social Security >> d-so.org/l/xxxxx\n\nDSS\nEnd2End",
    )

    // Pharmacy notices from a store that also sends coupons must never be filtered.
    private val transactional = listOf(
        "CVS Pharmacy: Your prescription is ready for pickup at 123 Main St. Reply STOP to opt out",
        "CVS Pharmacy: Your refill is ready. Questions? Call 800-555-0100. Reply HELP for help, STOP to end",
        "CVS: Your order #12345 has shipped. Track it: cvs.com/track. Reply STOP to opt out",
        "Walgreens: Reminder of your appointment tomorrow at 10:00 AM. Reply C to confirm, STOP to end",
        // A bank alert for the user's own political donation flagged the bank's number once.
        "BofA: Credit card charge \$515.00, credit card - 4111, ACTBLUE  ALEXANDRIA.OC, 06/03/26.  STOP to end account texts",
        "BofA: (Declined) Credit card charge \$1,524.29, credit card - 4111, Quality Plumbing, 04/02/26.  STOP to end account texts",
        "Chase: A \$25.00 debit card transaction to WINRED was made on your account ending in 1234.",
        "ActBlue: Your contribution of \$25.00 to Smith for Congress was processed. View your receipt: actblue.com/r/xxxx",
        "Thank you! Here is your donation receipt from ActBlue for \$10.00. Reply STOP to opt out",
    )

    // Service notices with a brand prefix + opt-out footer are not promotions.
    private val serviceNotices = listOf(
        "BofA: Financial centers in your area may be temporarily closed or hours may be modified. For latest info, visit our website. TextSTOPtoStop",
        "Reminder: your dentist appointment is Tuesday at 3pm. Reply C to confirm or STOP to opt out",
        "CVS Pharmacy: Store hours have changed for the holiday. Reply STOP to opt out",
        "PSE: Power is restored at 123 MAIN ST. The cause was equipment failure. Reply STOP to end",
        "Alaska Airlines: Your flight 123 to SEA is boarding at gate B4. Reply STOP to opt out",
        "Seattle Public Schools: All schools are closed tomorrow due to snow. Reply STOP to end",
        "Your table at Canlis is ready. Reply STOP to opt out",
    )

    @Test
    fun serviceNoticesAreNotPromotions() {
        for (text in serviceNotices) {
            val r = classifier.classify(text, sender = "692632")
            assertFalse("score=${r.score}, ${r.category} ${r.reasons}: $text", r.isSpam)
        }
    }

    @Test
    fun neverFiltersTransactionalNotices() {
        for (text in transactional) {
            val r = classifier.classify(text, sender = "287898")
            assertFalse("score=${r.score}, ${r.category} ${r.reasons}: $text", r.isSpam)
            // Not even a flagged sender can hide these.
            val tainted = Classifier(taintedSenders = listOf("287898")).classify(text, sender = "287898")
            assertFalse("tainted ${tainted.score} ${tainted.reasons}: $text", tainted.isSpam)
        }
    }

    private val commercial = listOf(
        "birddogs: Last Call on Sharehouse Shorts!\n\nGet 'em now, we aren't making more of these...\n\nhttps://birddogs.pscrpt.io/xxxx\n\n...until next summer.\n\np.s. sorry about the incorrect contact card in our last text. Save this new one, I pinky promise it works.",
        "CVS ExtraCare: School's back! Be prepared with \$3 off your \$10 pain relief, allergy or immunity support purchase. Tap link to send to card: i.cvs.com/xxxx",
        "birddogs: \"Somehow perfectly acceptable at work\" - HR\n\nBrand new pants for fall:\nhttps://birddogs.pscrpt.io/xxxx\n\nDress pants with undressed comfort.",
        "Flash sale! 30% off everything today only. Reply STOP to opt out",
        "FLASH SALE TODAY: 30% off everything. Shop shop.example.com/l/abc123 Reply STOP to opt out",
        "This month only! College students can save an extra 10% with Safeway forU. Txt STOP 2 end",
        "Shop Name: Heads up Alex your £12.54 store credit expires tomorrow!\n\nUse this code at checkout before it goes:\nCREDIT-XXXXXXXX \n\nSHOP HERE: https://mcsms.io/xxxx\n\n\nText STOP to opt out",
        "Your 20% coupon expires tonight. Shop now at example.com",
        "Last chance! Ends at midnight. Add to cart and use code SAVE",
        "Hey Alex, this is Cindy with a local roofing group here in WA. We have huge discounts on roof repairs and replacements. Would you like a quote?",
        "Claim your FREE DVD box set of the online course from Example College: \"The Genesis Story\" >> xxxxxx.org/b/xxxxxx\n\nStopToEnd",
        "Check out what's new this week: example.com/new\n\nStop2End",
        "Hey Alex, thanks for being with us this year! Reply STOP to opt out",
        "Hey Alex, Rob at GV Solutions. Ready to simplify the sale of 123 Main Cir? We're experts in fair dealings. Ready for a chat?",
    )

    private val phishing = listOf(
        "USPS: Your package could not be delivered due to an incomplete address. Update here: usps-redeliver.top/xx",
        "Toll Services: You have an unpaid toll balance of \$6.99. Pay within 24 hours to avoid late fees: ezdrive-pay.xyz",
        "Your Apple ID has been locked due to unusual sign-in activity. Verify your account: apple-id-check.icu",
        "Congratulations! You have won a \$500 gift card. Claim your reward: bit.ly/xyz",
        "Diane are u getting this",
        "Hi Anna. I just got back from a trip to Italy. Currently in SF. Could you drop my dog off at my place before 6 pm today? Thanks :)",
    )

    @Test
    fun flagsMorePoliticalMessages() {
        for (text in morePolitical) {
            val r = classifier.classify(text, sender = "+12065550100")
            assertEquals("score=${r.score}, ${r.reasons}: $text", Classifier.Category.POLITICAL, r.category)
        }
    }

    @Test
    fun flagsCommercialMessages() {
        for (text in commercial) {
            val r = classifier.classify(text, sender = "+12065550100")
            assertEquals("score=${r.score}, ${r.reasons}: $text", Classifier.Category.COMMERCIAL, r.category)
        }
    }

    @Test
    fun flagsPhishing() {
        for (text in phishing) {
            val r = classifier.classify(text, sender = "+12065550100")
            assertEquals("score=${r.score}, ${r.reasons}: $text", Classifier.Category.PHISHING, r.category)
        }
    }

    @Test
    fun disabledCategoriesAreNotFiltered() {
        val politicalOnly = Classifier(enabled = setOf(Classifier.Category.POLITICAL))
        assertFalse(politicalOnly.classify(commercial[1]).isSpam)
        assertTrue(politicalOnly.classify(political[0]).isSpam)
    }

    @Test
    fun taintOnlyAppliesToPolitical() {
        val c = Classifier(taintedSenders = listOf("5042944686"))
        val r = c.classify("Thanks for being with us this year!", sender = "+15042944686")
        assertEquals(Classifier.Category.POLITICAL, r.category)
        val noPolitical = Classifier(taintedSenders = listOf("5042944686"),
            enabled = setOf(Classifier.Category.COMMERCIAL, Classifier.Category.PHISHING))
        assertFalse(noPolitical.classify("Thanks for being with us this year!", sender = "+15042944686").isSpam)
    }

    @Test
    fun flagsPoliticalMessages() {
        for (text in political) {
            val result = classifier.classify(text)
            assertTrue("Expected political (score=${result.score}, ${result.reasons}): $text", result.isSpam)
        }
    }

    @Test
    fun flagsRealInboxPreviews() {
        for (text in realInboxPreviews) {
            val result = classifier.classify(text, sender = "(302) 464-8095")
            assertTrue("Expected political (score=${result.score}, ${result.reasons}): $text", result.isSpam)
        }
    }

    @Test
    fun leavesNormalMessagesAlone() {
        for (text in normal) {
            val result = classifier.classify(text)
            assertFalse("Expected normal (score=${result.score}, ${result.reasons}): $text", result.isSpam)
        }
    }

    @Test
    fun verificationCodesAreNeverFlagged() {
        val text = "Paid for by Smith for Congress. Your verification code is 123456. Donate at actblue.com"
        assertFalse(classifier.classify(text).isSpam)
    }

    @Test
    fun customKeywordFlagsOnItsOwn() {
        val custom = Classifier(customKeywords = listOf("Jane Doe"))
        val result = custom.classify("A message from Jane Doe about the town meeting")
        assertTrue(result.isSpam)
        assertTrue(result.reasons.contains("Custom keyword: Jane Doe"))
        assertFalse(custom.classify("A message from Jane Doer").isSpam)
    }

    @Test
    fun fingerprintChangesOnlyWhenFilteringChanges() {
        val base = Classifier.fingerprint(listOf("Jane Doe"), listOf("+1 (555) 123-4567"))
        assertEquals(base, Classifier.fingerprint(listOf(" jane doe "), listOf("5551234567")))
        assertFalse(base == Classifier.fingerprint(listOf("Jane Doe", "Bob"), listOf("5551234567")))
        assertFalse(base == Classifier.fingerprint(listOf("Jane Doe"), emptyList()))
        assertFalse(base == Classifier.fingerprint(listOf("Jane Doe"), listOf("5551234567"), setOf(Classifier.Category.POLITICAL)))
    }

    @Test
    fun everythingFromATaintedSenderIsFlagged() {
        val c = Classifier(taintedSenders = listOf("+15042944686"))
        val result = c.classify("Thanks for being with us this year!", sender = "(504) 294-4686")
        assertTrue(result.isSpam)
        assertTrue(result.reasons.contains(Classifier.TAINTED_REASON))
        assertFalse(c.classify("Thanks for being with us this year!", sender = "(504) 294-0000").isSpam)
    }

    @Test
    fun taintedSenderStillCannotHideVerificationCodes() {
        val c = Classifier(taintedSenders = listOf("90999"))
        assertFalse(c.classify("Your verification code is 482913", sender = "90999").isSpam)
    }

    @Test
    fun allowListBeatsTaint() {
        val c = Classifier(allowedSenders = listOf("5042944686"), taintedSenders = listOf("5042944686"))
        assertFalse(c.classify("Chip in \$5 at actblue.com", sender = "+15042944686").isSpam)
    }

    @Test
    fun allowListedSenderIsNeverFlagged() {
        val custom = Classifier(allowedSenders = listOf("+1 (555) 123-4567"))
        val result = custom.classify(political[0], sender = "5551234567")
        assertFalse(result.isSpam)
        assertEquals(0.0, result.score, 0.0)
    }

    @Test
    fun shortCodeAddsWeight() {
        val result = classifier.classify("Vote early this year!", sender = "88022")
        assertTrue(result.reasons.contains("Sent from a short code"))
    }

    @Test
    fun normalizesSenders() {
        assertEquals("5551234567", Classifier.normalizeSender("+1 (555) 123-4567"))
        assertEquals("88022", Classifier.normalizeSender("88022"))
        assertEquals("jess smith", Classifier.normalizeSender("  Jess Smith "))
    }

    @Test
    fun wrongNameGreetingsAreScams() {
        val named = Classifier(ownerNames = listOf("Alex", " alexander "))
        for (text in listOf(
            "Hi Anna. Are you free for lunch next week?",
            "Hey Jessica, it's been a while! How have you been?",
            "Good morning Linda",
            "Diane are u getting this",
        )) {
            val r = named.classify(text, sender = "+12065550100")
            assertEquals("score=${r.score}, ${r.reasons}: $text", Classifier.Category.PHISHING, r.category)
        }
        for (text in listOf(
            "Hi Alex. Running 10 min late.",
            "Alexander, can you call me back?",
            "Hi Alex, I just got back from a trip. Could you pick up my keys?",
            "Hi there! See you at 5",
            "Hey Mom, home by 7",
            "Hi Team, the meeting moved to 3",
            "Where are you?",
            "Hey Kevin's mom, it's Sarah",
            "Hurry, only 3 left! See you at the sale",
        )) {
            val r = named.classify(text, sender = "+12065550100")
            assertFalse("score=${r.score}, ${r.reasons}: $text", r.isSpam)
        }
        // Without your names, a greeting by name is only a weak hint.
        assertFalse(classifier.classify("Hi Anna. Are you free for lunch next week?").isSpam)
    }

    @Test
    fun ownerNamesChangeTheFingerprint() {
        assertFalse(Classifier.fingerprint(emptyList(), emptyList()) ==
            Classifier.fingerprint(emptyList(), emptyList(), ownerNames = listOf("Alex")))
    }

    @Test
    fun stopRepliesUseTheFootersKeyword() {
        assertEquals("STOP", Classifier.stopKeyword("Chip in now! Reply STOP to quit"))
        assertEquals("STOP", Classifier.stopKeyword("Flip the senate\n\nStop2End"))
        assertEquals("END", Classifier.stopKeyword("Vote today!\nEnd2End"))
        assertEquals("STOPALL", Classifier.stopKeyword("Share your opinion STOPALL 2 end"))
        assertEquals(null, Classifier.stopKeyword("Hey, are we still on for dinner?"))
    }

    @Test
    fun onlyNumbersAndShortCodesCanBeRepliedTo() {
        assertTrue(Classifier.canReplyTo("+1 (206) 555-0100"))
        assertTrue(Classifier.canReplyTo("88022"))
        assertFalse(Classifier.canReplyTo("d4vtcnbs@rcs.google.com"))
        assertFalse(Classifier.canReplyTo("CVS"))
        assertFalse(Classifier.canReplyTo("1234"))
    }

    @Test
    fun unsubscribeConfirmationsAreNotViolations() {
        assertTrue(Classifier.isOptOutConfirmation("You have been unsubscribed and will no longer receive messages."))
        assertTrue(Classifier.isOptOutConfirmation("You've opted out. No more msgs will be sent."))
        assertFalse(Classifier.isOptOutConfirmation("Last chance to chip in before midnight!"))
        assertTrue(Classifier.isOptOutKeyword(" stop "))
        assertTrue(Classifier.isOptOutKeyword("END"))
        assertFalse(Classifier.isOptOutKeyword("stop by later?"))
    }
}
