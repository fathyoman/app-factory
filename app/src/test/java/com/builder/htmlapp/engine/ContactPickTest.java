package com.builder.htmlapp.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/**
 * اختيار جهة الاتصال: اللي بيتأكد منه هنا إن «اتصل بماما» بيلاقي «أمى»، وإن اسمين بنفس الاسم
 * بيرجعوا الاتنين (الصفحة تسأل) مش أول واحد، وإن اللي مش موجود بيرجع NONE مش تخمين.
 *
 * اللي مابيتأكدش منه: إن جهاز فتحي فيه الأسماء دي. ده بيجي من ContactsContract على الموبايل.
 * المنطق هنا نقي، فالاختبار بيشتغل على الـJVM من غير أندرويد.
 */
public class ContactPickTest {

    private static ContactPick.Row row(String name, String number) {
        return new ContactPick.Row("1", name, number, "موبايل");
    }

    private static List<ContactPick.Row> rows(ContactPick.Row... r) {
        return new ArrayList<>(Arrays.asList(r));
    }

    @Test public void oneMatchGivesItsNumber() {
        ContactPick.Pick p = ContactPick.pick("محمد",
            rows(row("محمد على", "01000000001"), row("سارة", "01000000002")));
        assertEquals(ContactPick.Kind.ONE, p.kind());
        assertEquals(1, p.rows().size());
        assertEquals("01000000001", p.rows().get(0).number);
    }

    @Test public void twoPeopleWithTheSameNameAskInsteadOfPicking() {
        ContactPick.Pick p = ContactPick.pick("محمد",
            rows(row("محمد على", "01000000001"), row("محمد حسن", "01000000002")));
        assertEquals(ContactPick.Kind.MANY, p.kind());
        assertEquals(2, p.rows().size());
    }

    @Test public void exactNameBeatsAPartialOne() {
        ContactPick.Pick p = ContactPick.pick("محمد",
            rows(row("محمد على", "01000000001"), row("محمد", "01000000003")));
        assertEquals(ContactPick.Kind.ONE, p.kind());
        assertEquals("01000000003", p.rows().get(0).number);
    }

    @Test public void nothingMatchingIsNoneNotAGuess() {
        ContactPick.Pick p = ContactPick.pick("خالتو",
            rows(row("محمد على", "01000000001"), row("سارة", "01000000002")));
        assertEquals(ContactPick.Kind.NONE, p.kind());
        assertTrue(p.rows().isEmpty());
    }

    @Test public void arabicNameWithADigitPicksTheNumberedContact() {
        ContactPick.Pick p = ContactPick.pick("محمد ٢",
            rows(row("محمد", "01000000001"), row("محمد 2", "01000000002")));
        assertEquals(ContactPick.Kind.ONE, p.kind());
        assertEquals("01000000002", p.rows().get(0).number);
    }

    @Test public void arabicIndicDigitsFindTheNumberInAnyFormat() {
        ContactPick.Pick p = ContactPick.pick("٠١٠٠١٢٣٤٥٦٧",
            rows(row("محمد", "+20 100 123 4567"), row("سارة", "01000000002")));
        assertEquals(ContactPick.Kind.ONE, p.kind());
        assertEquals("محمد", p.rows().get(0).name);
    }

    @Test public void mamaFindsTheMotherSavedAsOmmi() {
        ContactPick.Pick p = ContactPick.pick("ماما",
            rows(row("أمى", "01000000009"), row("سارة", "01000000002")));
        assertEquals(ContactPick.Kind.ONE, p.kind());
        assertEquals("01000000009", p.rows().get(0).number);
    }

    @Test public void aSavedMamaBeatsTheKinSynonym() {
        ContactPick.Pick p = ContactPick.pick("ماما",
            rows(row("أمى", "01000000009"), row("ماما", "01000000007")));
        assertEquals(ContactPick.Kind.ONE, p.kind());
        assertEquals("01000000007", p.rows().get(0).number);
    }

    @Test public void diacriticsAndTatweelAreIgnored() {
        ContactPick.Pick p = ContactPick.pick("مُحَمَّد",
            rows(row("محمـــد", "01000000001")));
        assertEquals(ContactPick.Kind.ONE, p.kind());
        assertEquals("01000000001", p.rows().get(0).number);
    }

    @Test public void theSameNumberTwiceIsOneChoiceNotTwo() {
        ContactPick.Pick p = ContactPick.pick("محمد",
            rows(row("محمد", "01000000001"), row("محمد", "+20 100 000 0001")));
        assertEquals(ContactPick.Kind.ONE, p.kind());
        assertEquals(1, p.rows().size());
    }

    @Test public void oneContactWithTwoNumbersAsksWhichNumber() {
        ContactPick.Pick p = ContactPick.pick("محمد",
            rows(row("محمد", "01000000001"), row("محمد", "01100000002")));
        assertEquals(ContactPick.Kind.MANY, p.kind());
        assertEquals(2, p.rows().size());
    }

    @Test public void digitsKeepsOneLeadingPlusOnly() {
        assertEquals("+201001234567", ContactPick.digits("+20 100 123 4567"));
        assertEquals("01001234567", ContactPick.digits("٠١٠٠١٢٣٤٥٦٧"));
        assertEquals("", ContactPick.digits("ماما"));
    }

    @Test public void normalizeFoldsTheArabicLettersPeopleType() {
        assertEquals(ContactPick.normalize("أحمد"), ContactPick.normalize("احمد"));
        assertEquals(ContactPick.normalize("فاطمة"), ContactPick.normalize("فاطمه"));
        assertEquals(ContactPick.normalize("مصطفى"), ContactPick.normalize("مصطفي"));
    }
}
