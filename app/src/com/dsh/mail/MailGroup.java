package com.dsh.mail;

import java.util.ArrayList;
import java.util.List;

/** Групповой чат: общий ключ лежит в crypto под threadKey. */
public class MailGroup {
    public long accountId;
    public String threadKey = "";
    public String groupId = "";
    public String name = "";
    public int members;
    public long created;

    public static class Member {
        public String email = "";
        public String name = "";
        public boolean invited;

        public Member() {
        }

        public Member(String email, String name, boolean invited) {
            this.email = email == null ? "" : email.trim();
            this.name = name == null ? "" : name.trim();
            this.invited = invited;
        }
    }

    public List<Member> memberList() {
        return new ArrayList<Member>();
    }
}
