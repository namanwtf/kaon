package io.github.namanwtf.kaon.prediction

/**
 * Words never offered unprompted: no dictionary word pair or sentence start puts one of these on the strip or on a flick-up
 * key with nothing typed (sexual and identity words, and the vocabulary of web spam that the book-and-web bigram source is
 * full of: "free porn", "hot teens", "my products"). The same list as `tools/dicts/curated/never_unprompted.txt`, which the
 * dictionary build applies (a test keeps the two equal); held here too so dictionaries built before the list are covered.
 *
 * They stay ordinary words: typing their letters completes and corrects them as before, and the user's own pairs (words they
 * typed after each other themselves) can still bring them back.
 */
object UnpromptedWords {
    /** The list, lower case. */
    val WORDS: Set<String> = (
        "porn porno porns pornography pornographic sex sexy sexual sexually sexuality nude nudes nudity naked xxx xx " +
        "teen teens teenage penis penises vagina vaginas vulva clitoris orgasm orgasms erotic erotica fetish fetishes " +
        "kinky bondage incest voyeur lingerie babes milf milfs hentai escort escorts hooker hookers stripper strippers " +
        "webcam webcams busty blonde blondes booty boobs tits ass anal oral cock dick pussy cum horny masturbation " +
        "masturbate ejaculation semen upskirt topless panties panty thong fucking fuck slut sluts whore whores bitch " +
        "rape raped raping rapist gangbang threesome shemale tranny playboy adult adults knotting flashing pics mature " +
        "dating hardcore softcore swingers gay gays lesbian lesbians bisexual homosexual homosexuals transgender " +
        "transsexual trans queer black blacks white whites asian asians african africans ebony latina latinas latino " +
        "latinos arab arabs negro jewish jew jews muslim muslims islamic christian christians hindu hindus sikh sikhs " +
        "buddhist catholic catholics chinese japanese korean indian indians mexican mexicans russian russians viagra " +
        "cialis levitra tramadol xanax valium phentermine soma pharmacy pills casino casinos poker slots gambling " +
        "betting roulette blackjack loans loan payday mortgage mortgages refinance products download downloads ringtone " +
        "ringtones wallpaper wallpapers mp3 torrent torrents keygen rapidshare listings directory hotels hosting domain " +
        "domains shipping clips gallery galleries rentals site sites website websites webpage homepage eligibility customer " +
        "customers recent "
        ).trim().split(' ').toHashSet()

    /** True if [word] (lower case) must not be offered unprompted. */
    fun blocked(word: String): Boolean = word in WORDS
}
