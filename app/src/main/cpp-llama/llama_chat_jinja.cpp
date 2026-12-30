// Jinja chat-template bridge for K2 Horizon (Jais 3).
// llama_chat_apply_template intentionally supports only a fixed built-in template list;
// K2 Horizon requires llama.cpp's common Jinja runtime.
#include "chat.h"
#include "llama.h"

#include <cstdlib>
#include <cstring>
#include <string>
#include <utility>

extern "C" char * nova_apply_k2_chat_template(const struct llama_model * model,
                                               const char * system,
                                               const char * user,
                                               int32_t * output_len) {
    if (model == nullptr || user == nullptr || output_len == nullptr) return nullptr;
    *output_len = 0;
    try {
        auto templates = common_chat_templates_init(model, "");
        if (!templates) return nullptr;

        common_chat_templates_inputs inputs;
        inputs.use_jinja = true;
        inputs.add_generation_prompt = true;
        inputs.enable_thinking = true;
        inputs.chat_template_kwargs["reasoning_effort"] = "high";

        /* Preserve the template's built-in default system prompt when Nova has no system text.
           When Nova does supply its persona/instructions, pass that exact system turn. */
        if (system != nullptr && system[0] != '\0') {
            common_chat_msg sys;
            sys.role = "system";
            sys.content = system;
            inputs.messages.push_back(std::move(sys));
        }

        common_chat_msg usr;
        usr.role = "user";
        usr.content = user;
        inputs.messages.push_back(std::move(usr));

        const auto formatted = common_chat_templates_apply(templates.get(), inputs);
        // The pinned llama.cpp renders into common_chat_prompt (template parts + user parts),
        // not a plain string; str() is what flattens it back to the text we hand to the model.
        const std::string prompt = formatted.prompt.str();
        if (prompt.empty() || prompt.size() > 1024 * 1024) return nullptr;

        char * result = static_cast<char *>(std::malloc(prompt.size()));
        if (result == nullptr) return nullptr;
        std::memcpy(result, prompt.data(), prompt.size());
        *output_len = static_cast<int32_t>(prompt.size());
        return result;
    } catch (...) {
        return nullptr;
    }
}
