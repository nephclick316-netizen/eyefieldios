import { useNavigate } from "react-router-dom";
import { ArrowLeft, Lock, Smartphone } from "lucide-react";
import { Button } from "@/components/ui/button";

const PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=com.nephclick.eyefield";

/**
 * Chat is end-to-end encrypted and only available in the EyeField mobile app.
 * Every web link to /chat (profiles, products, settings) lands here.
 */
const Chat = () => {
  const navigate = useNavigate();

  return (
    <div className="min-h-screen bg-background text-foreground flex items-center justify-center px-4 py-10">
      <div className="w-full max-w-md text-center space-y-6">
        <button
          onClick={() => navigate(-1)}
          className="inline-flex items-center gap-2 text-sm text-muted-foreground hover:text-foreground"
        >
          <ArrowLeft size={16} /> Back
        </button>

        <div className="mx-auto w-16 h-16 rounded-2xl bg-accent/10 flex items-center justify-center">
          <Lock className="text-accent" size={28} />
        </div>

        <div className="space-y-2">
          <h1 className="text-2xl font-bold">Chat is in the EyeField app</h1>
          <p className="text-muted-foreground">
            Messages are end-to-end encrypted, so only you and the person you're talking to can read
            them. To keep them that way, chat is only available in the EyeField mobile app.
          </p>
        </div>

        <div className="flex flex-col gap-3">
          <Button asChild className="h-12 rounded-2xl">
            <a href={PLAY_STORE_URL} target="_blank" rel="noopener noreferrer">
              <Smartphone size={18} className="mr-2" /> Get EyeField for Android
            </a>
          </Button>
          <Button variant="outline" className="h-12 rounded-2xl" onClick={() => navigate("/joineyefieldtester")}>
            Join the iPhone beta
          </Button>
        </div>
      </div>
    </div>
  );
};

export default Chat;
