package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CaptionIngredientsTest {
    @Test
    fun findsTheEmbedOfAPostOrReel() {
        assertEquals("https://www.instagram.com/reel/Dd-_1/embed/captioned/", instagramEmbed("https://www.instagram.com/reel/Dd-_1/?igsh=x"))
        assertEquals("https://www.instagram.com/reel/Ab1/embed/captioned/", instagramEmbed("https://instagram.com/reels/Ab1"))
        assertEquals("https://www.instagram.com/p/Ab1/embed/captioned/", instagramEmbed("https://www.instagram.com/someone/p/Ab1/"))
        assertNull(instagramEmbed("https://www.instagram.com/someone/"))
        assertNull(instagramEmbed("https://notinstagram.com/p/Ab1/"))
    }

    @Test
    fun readsTheListUnderAHeadingUpToTheMethod() {
        val page = """
            tester
            12,000 likes
            Banana Brownies 🍌
            You'd never guess they're made with healthy ingredients.

            What you’ll need:
            - 3 bananas
            - 1/3 cup cocoa powder
            - Dash of salt
            - Chopped dark chocolate

            How to Make Them:
            1. Soak the dates in water.
            #baking
            View all 88 comments
        """.trimIndent()
        assertEquals(listOf("3 bananas", "1/3 cup cocoa powder", "Dash of salt", "Chopped dark chocolate"), captionIngredients(page))
    }

    @Test
    fun keepsPartsAndDropsEmojiAndSubHeadings() {
        val page = "INGREDIENTS (serves 2)\n\n🍝 200g pasta\n✅ Äpfel\n\nFor the sauce:\n½ onion\n1.5 tbsp oil\n\nSave this for later!\n- not food"
        assertEquals(listOf("200g pasta", "Äpfel", "½ onion", "1.5 tbsp oil"), captionIngredients(page))
    }

    @Test
    fun readsOneLineListsAndListsWithoutAHeading() {
        assertEquals(listOf("2 eggs", "1 banana", "oats"), captionIngredients("Ingredients: 2 eggs, 1 banana, oats"))
        assertEquals(listOf("2 eggs", "100 g oats", "honey"), captionIngredients("So good\n2 eggs\n100 g oats\n• honey\nMix and bake"))
    }

    @Test
    fun ignoresCaptionsWithoutAList() {
        assertEquals(emptyList(), captionIngredients("Comment RECIPE and I'll send it!\n138 posts · 1K followers\n#food"))
        assertEquals(emptyList(), captionIngredients("Warm up:\n1. Squat\n2. Lunge\n3. Plank"))
    }
}
