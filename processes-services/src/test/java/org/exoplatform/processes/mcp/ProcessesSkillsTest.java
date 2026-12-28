/*
 * Copyright (C) 2026 eXo Platform SAS
 *
 *  This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <gnu.org/licenses>.
 */
package org.exoplatform.processes.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The skills Processes ships, checked against the rules the assistant applies
 * when it loads them, so that a broken skill fails the build instead of being
 * skipped at start with a WARN, and against the rules my-requests carries
 * (EXO-95692): the user's own requests come from get_my_requests alone, the
 * pending ones with pending = true, a request's state from its flags.
 */
public class ProcessesSkillsTest {

  /** The skills the index lists, in its order. */
  private static final List<String> SKILLS           = List.of("my-requests");

  /** The label the assistant's administration shows for the add-on. */
  private static final String       ADDON            = "Processes";

  /** The Work Areas category the skills are filed under. */
  private static final String       CATEGORY         = "workAreaProcessesCategory";

  /** The longest description the assistant accepts. */
  private static final int          MAX_DESCRIPTION  = 1024;

  /**
   * The SHA-256 of the my-requests body as reviewed (EXO-95692, EXO-98250, EXO-98464, EXO-98504): a
   * change to any of its sentences fails this test until the rules above and this
   * digest are updated together.
   */
  private static final String       MY_REQUESTS_BODY = "974f71a5b49b7885500613277d9b12e8315116b35b4a6c98f785390fbc0e9c30";

  /**
   * The SHA-256 of what the assistant compares my-requests with a question
   * by: its name's words, its description and its examples. The questions of
   * the ai add-on's test file skill-selection/eva-alerts-to-decide.json were
   * measured on this text (EXO-98250): whoever updates this digest measures
   * them again and updates that file, which no build checks against this one.
   */
  private static final String       MY_REQUESTS_TEXT = "cb6e285974a4a20f16e25c99943dd0c24a5bc840653803696a93c54cbb2ef0b4";

  /**
   * The English chat bundle, in the webapp module, where the assistant reads
   * a shipped skill's title in the reader's language (EXO-95865) and Crowdin
   * translates it.
   */
  private static final Path         CHAT_BUNDLE      = Path.of("..",
                                                               "processes-webapp",
                                                               "src",
                                                               "main",
                                                               "resources",
                                                               "locale",
                                                               "portlet",
                                                               "AiAgentChat_en.properties");

  /** The key of a shipped skill's title in the chat bundle, as the assistant reads it. */
  private static final String       SKILL_TITLE_KEY  = "AiAgentChat.skill.%s.title";

  /** A frontmatter line: a key, then its value, quoted or not. */
  private static final Pattern      FRONTMATTER_LINE = Pattern.compile("^\\s*([a-z-]+):\\s*(.*)$");

  /**
   * The index lists every shipped skill and names the add-on. Mutation: the
   * skill removed from the index, or the add-on label changed, and this test
   * fails.
   *
   * @throws Exception never
   */
  @Test
  public void theIndexListsEverySkill() throws Exception {
    JsonNode index = JsonMapper.shared().readTree(resource("/ai-skills.json"));
    assertEquals(ADDON, index.get("addon").asString());
    List<String> listed = new ArrayList<>();
    index.get("skills").forEach(name -> listed.add(name.asString()));
    assertEquals(SKILLS, listed);
  }

  /**
   * Every skill the index lists has its title in the English chat bundle
   * (EXO-95865), where Crowdin translates it, and that title is the skill
   * file's own exo-title, so an English reader reads the same title through
   * either. Mutation: a key removed, or a title changed in one place only,
   * and this test fails.
   *
   * @throws Exception never
   */
  @Test
  public void everySkillHasItsTitleInTheEnglishBundle() throws Exception {
    Properties bundle = new Properties();
    try (Reader reader = Files.newBufferedReader(CHAT_BUNDLE, StandardCharsets.UTF_8)) {
      bundle.load(reader);
    }
    JsonNode skills = JsonMapper.shared().readTree(resource("/ai-skills.json")).get("skills");
    assertTrue(skills.size() > 0);
    for (JsonNode node : skills) {
      String name = node.asString();
      String title = frontmatter(skill(name)).get("exo-title");
      assertNotNull(name + " has no exo-title", title);
      assertEquals(name + " has another title in the English bundle", title, bundle.getProperty(SKILL_TITLE_KEY.formatted(name)));
    }
  }

  /**
   * Each skill is valid for the assistant: its name is its folder's, its
   * description is set and short enough, it applies to EVA, it is filed under
   * the Processes work area, its optional tools are among its allowed ones,
   * every allowed tool is a Processes tool, and every Processes tool its body
   * names is allowed. Mutation: the name changed, an optional tool not
   * allowed, an allowed tool renamed, or a tool named in the body left out of
   * allowed-tools, and this test fails.
   *
   * @throws Exception never
   */
  @Test
  public void everySkillIsValidForTheAssistant() throws Exception {
    Set<String> tools = new HashSet<>();
    JsonMapper.shared()
              .readTree(resource("/ai-tool-definitions.json"))
              .get("tools")
              .forEach(tool -> tools.add(tool.get("name").asString()));
    for (String name : SKILLS) {
      String text = skill(name);
      Map<String, String> frontmatter = frontmatter(text);
      String body = body(text);
      assertEquals(name, frontmatter.get("name"));
      String description = frontmatter.get("description");
      assertNotNull(name, description);
      assertTrue(name, !description.isBlank() && description.length() <= MAX_DESCRIPTION);
      assertTrue(name, words(frontmatter.get("exo-agents")).contains("COMPLETION"));
      assertEquals(name, CATEGORY, frontmatter.get("exo-category"));
      Set<String> allowed = words(frontmatter.get("allowed-tools"));
      assertTrue(name + " " + allowed, allowed.containsAll(words(frontmatter.get("exo-optional-tools"))));
      assertTrue(name + " " + allowed, tools.containsAll(allowed));
      for (String tool : tools) {
        if (Pattern.compile("\\b" + tool + "\\b").matcher(body).find()) {
          assertTrue(name + " names " + tool + " outside allowed-tools", allowed.contains(tool));
        }
      }
    }
  }

  /**
   * my-requests reads the pending requests with pending = true and no status,
   * names the 50 cap of both lists, makes both calls for one named request,
   * keeps each id once and answers for the highest one, naming the older
   * matches still pending, finds a request to cancel among the pending ones,
   * never reads the user's requests from get_pending_approvals, and tells a
   * request's state from its completed and canceled flags; it answers the
   * requests to approve and the processes apart, and names what it leaves out.
   * Mutation: any of the sentences these asserts name dropped or reworded, and
   * this test fails; the body's other wording is pinned by
   * {@link #myRequestsBodyIsTheReviewedOne()}.
   *
   * @throws Exception never
   */
  @Test
  public void myRequestsKeepsItsRules() throws Exception {
    String body = body(skill("my-requests"));
    assertTrue(body, body.contains("call get_my_requests once with pending = true and no status"));
    assertTrue(body, body.contains("When has_more is true, say these are the 50 most recent pending ones and there are more."));
    assertTrue(body, body.contains("make both calls, get_my_requests with pending = true and get_my_requests without pending"));
    assertTrue(body, body.contains("Never call get_pending_approvals for them"));
    assertTrue(body, body.contains("completed false: pending"));
    assertTrue(body, body.contains("completed true and canceled true: canceled"));
    assertTrue(body, body.contains("completed true and canceled false: decided"));
    assertTrue(body, body.contains("never from its column"));
    assertTrue(body, body.contains("each id once"));
    assertTrue(body, body.contains("Answer for the most recent of them (the highest id)"));
    assertTrue(body, body.contains("when other matching requests are still pending, say so beside it"));
    assertTrue(body, body.contains("50 most recent pending requests or their 50 most recent requests"));
    assertTrue(body, body.contains("find its id with get_my_requests pending = true, then cancel_work_request"));
    assertTrue(body, body.contains("list every one of them, one line each, with its id"));
    assertTrue(body, body.contains("Requests with the same title are different requests: never merge them."));
    assertTrue(body, body.contains("Give the count the tool returned in count; never count the requests yourself."));
    assertTrue(body, body.contains("Say there is none only when it returned none"));
    assertTrue(body, body.contains("listing each of them with its id and date; never state a number of matches you counted yourself."));
    assertTrue(body, body.contains("Call get_request_details on its id only when its description or its dates are asked for"));
    assertTrue(body, body.contains("name none of the others in its place"));
    assertTrue(body, body.contains("say it is not among the user's 50 most recent pending requests"));
    assertTrue(body, body.contains("Never say a closed request (completed true) is pending, and never say an open one (completed false) went through"));
    assertTrue(body, body.contains("for them, call get_pending_approvals and list each one with who submitted it"));
    assertTrue(body, body.contains("They are requests to handle: never say that one waits for an approval."));
    assertTrue(body, body.contains("give the two lists apart"));
    assertTrue(body, body.contains("when they ask for the process requests it counted, call it with for_me = true"));
    assertTrue(body, body.contains("call list_processes and answer from it"));
    assertTrue(body, body.contains("this skill does not apply"));
  }

  /**
   * The my-requests body is the reviewed text, byte for byte, so that no
   * sentence changes without the rules above being re-read (EXO-95692).
   * Mutation: any sentence of the body dropped or reworded, and this test
   * fails.
   *
   * @throws Exception never
   */
  @Test
  public void myRequestsBodyIsTheReviewedOne() throws Exception {
    byte[] hash = MessageDigest.getInstance("SHA-256").digest(body(skill("my-requests")).getBytes(StandardCharsets.UTF_8));
    assertEquals(MY_REQUESTS_BODY, HexFormat.of().formatHex(hash));
  }

  /**
   * my-requests leaves what the user's digital workers, scheduled agents and
   * email filters proposed, read in EVA › To decide, to the assistant's own tool
   * (EXO-98250), since the assistant may apply it to such a question too.
   * Mutation: the rule dropped, or its tool changed, and this test fails.
   *
   * @throws Exception never
   */
  @Test
  public void myRequestsLeavesEvaAlertsToTheAssistant() throws Exception {
    String body = body(skill("my-requests"));
    assertTrue(body, body.contains("What the user's digital workers, scheduled agents or email filters proposed"));
    assertTrue(body, body.contains("the calls kept for later from a chat, what waits in EVA › To decide (« alerts » for some users), or a follow-up on proposals already listed from there"));
    assertTrue(body, body.contains("none of this skill's rules applies to them"));
    assertTrue(body, body.contains("Never call get_pending_approvals or get_my_requests for them: call get_my_waiting_requests, loading it first"));
    assertTrue(body, body.contains("or, outside such a follow-up, when the question names nobody (« what requests wait for my approval? »), are not the user's requests"));
  }

  /**
   * The text my-requests is matched by is the measured one (EXO-98250), and
   * short enough for the assistant to read it whole. Mutation: a word of the
   * description or of the examples changed, and this test fails.
   *
   * @throws Exception never
   */
  @Test
  public void myRequestsIsMatchedByTheMeasuredText() throws Exception {
    Map<String, String> frontmatter = frontmatter(skill("my-requests"));
    String text = "my requests: " + frontmatter.get("description") + " " + frontmatter.get("exo-examples");
    assertTrue(text, text.length() <= 1000);
    byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
    assertEquals(MY_REQUESTS_TEXT, HexFormat.of().formatHex(hash));
  }

  /**
   * Reads a classpath resource.
   *
   * @param path the resource's path
   * @return its stream
   */
  private InputStream resource(String path) {
    InputStream stream = getClass().getResourceAsStream(path);
    assertNotNull(path, stream);
    return stream;
  }

  /**
   * Reads a skill's SKILL.md.
   *
   * @param name the skill's name
   * @return its text
   * @throws Exception when it can't be read
   */
  private String skill(String name) throws Exception {
    try (InputStream stream = resource("/skills/" + name + "/SKILL.md")) {
      return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  /**
   * Reads the frontmatter's keys, the metadata ones included, each value
   * unquoted.
   *
   * @param text the SKILL.md text
   * @return the values by key
   */
  private Map<String, String> frontmatter(String text) {
    assertTrue(text.startsWith("---\n"));
    String block = text.substring(4, text.indexOf("\n---", 4));
    Map<String, String> values = new HashMap<>();
    for (String line : block.split("\n")) {
      Matcher matcher = FRONTMATTER_LINE.matcher(line);
      if (matcher.matches() && !matcher.group(2).isEmpty()) {
        String value = matcher.group(2).trim();
        if (value.length() > 1 && value.startsWith("\"") && value.endsWith("\"")) {
          value = value.substring(1, value.length() - 1);
        }
        values.put(matcher.group(1), value);
      }
    }
    return values;
  }

  /**
   * @param text the SKILL.md text
   * @return what follows the frontmatter
   */
  private String body(String text) {
    return text.substring(text.indexOf("\n---", 4) + 4);
  }

  /**
   * @param value a space-separated list, or null
   * @return its words
   */
  private Set<String> words(String value) {
    return value == null || value.isBlank() ? Set.of() : new HashSet<>(Arrays.asList(value.trim().split("\\s+")));
  }

}
