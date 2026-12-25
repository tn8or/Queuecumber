// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

extension TopicNames {
    /// Words that on their own say nothing about what an episode is about.
    /// Lower case; Danish and English. The Android app has the same list.
    static let stopwords: Set<String> = [
        // English
        "episode", "episodes", "podcast", "podcasts", "show", "shows", "part", "today", "week", "weeks",
        "time", "times", "year", "years", "day", "days", "thing", "things", "people", "host", "hosts",
        "guest", "guests", "question", "questions", "minute", "minutes", "hour", "hours", "link", "links",
        "listener", "listeners", "way", "lot", "kind", "sort", "bit", "conversation", "talk", "story",
        "stories", "season", "series", "everything", "something", "anything", "nothing", "world", "life",
        "news", "update", "special", "bonus", "interview", "the", "and", "with", "this", "that", "you",
        // English everyday words
        "about", "above", "after", "again", "against", "also", "always", "among", "another", "around",
        "because", "been", "before", "being", "below", "best", "better", "between", "both", "bring",
        "came", "come", "comes", "could", "does", "doing", "done", "down", "during", "each", "even",
        "ever", "every", "first", "from", "gets", "getting", "give", "gives", "goes", "going", "good",
        "great", "have", "having", "here", "into", "just", "keep", "keeps", "know", "last", "like",
        "little", "look", "looks", "made", "make", "makes", "many", "maybe", "more", "most", "much",
        "must", "need", "never", "next", "only", "other", "others", "over", "really", "right", "same",
        "says", "should", "since", "some", "still", "such", "take", "takes", "tell", "than", "their",
        "them", "then", "there", "these", "they", "think", "those", "though", "through", "under", "until",
        "very", "want", "wants", "were", "what", "when", "where", "which", "while", "will", "would",
        "your", "yours", "here's", "what's", "it's", "we're", "they're", "don't", "isn't", "new", "how",
        "why", "who", "our", "out", "all", "are", "was", "has", "had", "not", "but", "can", "its", "his",
        "her", "him", "she", "one", "two", "three", "may", "now", "get", "got", "let", "see", "say", "use",
        "via", "per", "for", "off", "own", "too", "any", "few",
        // Danish
        "afsnit", "udsendelse", "uge", "ugen", "dag", "dage", "dagen", "år", "året", "gang", "gange",
        "ting", "tingene", "folk", "vært", "værter", "gæst", "gæster", "spørgsmål", "minut", "minutter",
        "timer", "lytter", "lyttere", "måde", "del", "samtale", "historie", "historier", "sæson", "serie",
        "alt", "noget", "intet", "verden", "liv", "livet", "nyheder", "snak", "og", "med", "det", "den",
        "der", "som", "har", "til", "jeg", "vi", "du", "de", "om", "på", "af",
        // Danish everyday words
        "altid", "aldrig", "andre", "andet", "anden", "bare", "blev", "bliver", "blive", "både", "deres",
        "dette", "disse", "efter", "eller", "endnu", "fordi", "fik", "fra", "får", "gør", "gøre", "havde",
        "hele", "helt", "hende", "hans", "hvad", "hvem", "hvor", "hvordan", "hvorfor", "hvilke", "hvis",
        "ikke", "inden", "imellem", "kan", "kom", "kommer", "komme", "kunne", "lige", "lidt", "man",
        "mange", "måske", "mellem", "men", "mere", "meget", "mest", "mig", "min", "mine", "nogle", "når",
        "også", "rigtig", "selv", "sig", "sin", "sine", "skal", "skulle", "stadig", "store", "stor", "så",
        "taler", "tager", "ved", "vil", "ville", "vores", "være", "været", "var", "end", "op", "ud", "ind",
        "nu", "jo", "da", "et", "en", "ny", "nye", "går",
        // Short words, both languages
        "a", "an", "in", "on", "at", "to", "of", "by", "is", "as", "if", "it", "he", "we", "my", "or",
        "so", "do", "be", "no", "up", "i", "er", "os", "ham", "hun", "han", "dem", "dig", "jer", "hver",
        "alle",
    ]
}
