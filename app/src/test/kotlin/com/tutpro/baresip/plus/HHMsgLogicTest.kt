package com.tutpro.baresip.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HHMsgLogicTest {
    @Test fun otp() {
        assertEquals("482913", HHMsgLogic.otpCode("Ваш код подтверждения: 482913. Никому не сообщайте"))
        assertEquals("7731", HHMsgLogic.otpCode("Your code is 7731"))
        assertEquals("55120", HHMsgLogic.otpCode("Ձեր կոդը՝ 55120"))
        assertNull(HHMsgLogic.otpCode("Встреча в 1530 у входа"))          // нет слова «код»
        assertNull(HHMsgLogic.otpCode("Код из 3 цифр: 123"))              // меньше 4 цифр
        assertNull(HHMsgLogic.otpCode("code +37491123456"))              // номер, не код
    }

    @Test fun links() {
        val t = "Сайт www.hh.am, почта a.b@mail.ru, звоните +374 91 12-34-56!"
        val l = HHMsgLogic.links(t)
        assertEquals(listOf("https://www.hh.am", "mailto:a.b@mail.ru", "tel:+37491123456"), l.map { it.url })
        assertEquals("www.hh.am", t.substring(l[0].start, l[0].end))      // запятая после ссылки не входит
        assertEquals("+374 91 12-34-56", t.substring(l[2].start, l[2].end))
        assertEquals(listOf("https://x.am/a?b=1"), HHMsgLogic.links("см. https://x.am/a?b=1.").map { it.url })
        assertEquals(emptyList<HHLink>(), HHMsgLogic.links("код 12345678 для входа"))   // одноразовый код — не номер
        assertEquals(emptyList<HHLink>(), HHMsgLogic.links("сумма 1500 драм"))
    }

    @Test fun quote() {
        assertEquals("«Привет»\n", HHMsgLogic.quote("\n Привет \nкак дела"))
        assertEquals("«" + "а".repeat(60) + "…»\n", HHMsgLogic.quote("а".repeat(80)))
    }

    @Test fun chatKey() {
        assertEquals(HHMsgLogic.chatKey("m", "tel:+37491123456"), HHMsgLogic.chatKey("m", "tel:091123456"))
        assertEquals("m|mms:12", HHMsgLogic.chatKey("m", "mms:12"))
        assertEquals("sip:1@x|bank", HHMsgLogic.chatKey("sip:1@x", "tel:BANK"))
    }

    @Test fun likeArg() = assertEquals("%50\\%\\_a\\\\%", HHMsgLogic.likeArg("50%_a\\"))
}
